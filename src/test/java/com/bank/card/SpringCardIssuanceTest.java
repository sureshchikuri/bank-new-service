package com.bank.card;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringCardIssuanceTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringCardIssuanceTest {
    @Configuration @EnableAutoConfiguration @EntityScan(basePackages={"com.bank.card","com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.card","com.bank.account","com.bank.customer","com.bank.ledger"}) @Import({CardIssuanceService.class,CardPinService.class,DebitCardPurchaseService.class,CreditCardPurchaseService.class,CreditCardRepaymentService.class,CardQueryService.class,CreditCardReconciliationService.class,com.bank.ledger.LedgerService.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired CardIssuanceService service;
    @Autowired CardPinService pins;
    @Autowired DebitCardPurchaseService purchases;
    @Autowired CreditCardPurchaseService creditPurchases;
    @Autowired CreditCardRepaymentService repayments;
    @Autowired CardQueryService queries;
    @Autowired CreditCardReconciliationService reconciliation;
    @Autowired PlatformTransactionManager manager;
    private long user(String role){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,? ,?)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    @Test void verifiesOwnershipRollbackAndConcurrentIssuance() throws Exception {
        long admin=user("ADMIN"),owner=user("CUSTOMER"),other=user("CUSTOMER");
        jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext,kyc_status) VALUES (?,'Test','1990-01-01','000','Test','test','test','VERIFIED')",owner);
        long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,owner);
        String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',2000)",customer,number);
        long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
        var pool=Executors.newFixedThreadPool(2);
        var daily=new BigDecimal("5000.00");
        var credit=BigDecimal.ZERO;
        try {
            assertEquals(403,assertThrows(ResponseStatusException.class,()->service.issue(owner,owner,account,Card.Type.DEBIT,daily,credit,"x")).getStatusCode().value());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->service.issue(admin,other,account,Card.Type.DEBIT,daily,credit,"x")).getStatusCode().value());
            jdbc.update("UPDATE customers SET kyc_status='PENDING' WHERE id=?",customer);
            assertEquals(409,assertThrows(ResponseStatusException.class,()->service.issue(admin,owner,account,Card.Type.DEBIT,daily,credit,"x")).getStatusCode().value());
            jdbc.update("UPDATE customers SET kyc_status='VERIFIED' WHERE id=?",customer);
            assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(s->{
                service.issue(admin,owner,account,Card.Type.DEBIT,daily,credit,"rollback");
                throw new IllegalStateException("rollback");
            }));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM bank_cards WHERE account_id=?",Long.class,account));
            var gate=new CyclicBarrier(2);
            Callable<CardIssuanceService.Receipt> issue=()->{
                gate.await(10,TimeUnit.SECONDS);
                return service.issue(admin,owner,account,Card.Type.DEBIT,daily,credit,"same");
            };
            var first=pool.submit(issue);var second=pool.submit(issue);
            var receipt=first.get(30,TimeUnit.SECONDS);
            assertEquals(receipt,second.get(30,TimeUnit.SECONDS));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM bank_cards WHERE account_id=?",Long.class,account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM card_issuance_requests WHERE admin_id=?",Long.class,admin));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->service.issue(admin,owner,account,Card.Type.DEBIT,daily,credit,"different")).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->service.issue(admin,owner,account,Card.Type.DEBIT,daily.add(BigDecimal.ONE),credit,"same")).getStatusCode().value());
            var creditCard=service.issue(admin,owner,account,Card.Type.CREDIT,daily,new BigDecimal("25000.00"),"credit");
            assertNotEquals(receipt.id(),creditCard.id());
            assertEquals("INACTIVE",jdbc.queryForObject("SELECT status FROM bank_cards WHERE id=?",String.class,creditCard.id()));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->pins.activate(other,receipt.id(),"1234")).getStatusCode().value());
            pins.activate(owner,receipt.id(),"1234");
            String hash=jdbc.queryForObject("SELECT pin_hash FROM bank_cards WHERE id=?",String.class,receipt.id());
            assertNotEquals("1234",hash);
            assertTrue(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches("1234",hash));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->pins.activate(owner,receipt.id(),"5678")).getStatusCode().value());
            assertEquals(CardPinService.Result.INCORRECT,pins.verify(owner,receipt.id(),"0000"));
            assertEquals(CardPinService.Result.VERIFIED,pins.verify(owner,receipt.id(),"1234"));
            assertEquals(0,jdbc.queryForObject("SELECT failed_pin_attempts FROM bank_cards WHERE id=?",Integer.class,receipt.id()));
            assertEquals(CardPinService.Result.INCORRECT,pins.verify(owner,receipt.id(),"0000"));
            var pinGate=new CyclicBarrier(2);
            Callable<CardPinService.Result> wrong=()->{
                pinGate.await(10,TimeUnit.SECONDS);
                return pins.verify(owner,receipt.id(),"0000");
            };
            var wrong1=pool.submit(wrong);var wrong2=pool.submit(wrong);
            assertEquals(java.util.Set.of(CardPinService.Result.INCORRECT,CardPinService.Result.BLOCKED),
                java.util.Set.of(wrong1.get(30,TimeUnit.SECONDS),wrong2.get(30,TimeUnit.SECONDS)));
            assertEquals(3,jdbc.queryForObject("SELECT failed_pin_attempts FROM bank_cards WHERE id=?",Integer.class,receipt.id()));
            assertEquals(CardPinService.Result.BLOCKED,pins.verify(owner,receipt.id(),"1234"));
            pins.activate(owner,creditCard.id(),"5678");
            pins.block(owner,creditCard.id());
            pins.block(owner,creditCard.id());
            assertEquals(CardPinService.Result.BLOCKED,pins.verify(owner,creditCard.id(),"5678"));
            assertEquals(403,assertThrows(ResponseStatusException.class,()->pins.authorizeReset(owner,owner,receipt.id())).getStatusCode().value());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->pins.authorizeReset(admin,other,receipt.id())).getStatusCode().value());
            pins.authorizeReset(admin,owner,receipt.id());
            assertNull(jdbc.queryForObject("SELECT pin_hash FROM bank_cards WHERE id=?",String.class,receipt.id()));
            assertEquals("INACTIVE",jdbc.queryForObject("SELECT status FROM bank_cards WHERE id=?",String.class,receipt.id()));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->pins.verify(owner,receipt.id(),"1234")).getStatusCode().value());
            pins.activate(owner,receipt.id(),"4321");
            assertEquals(CardPinService.Result.INCORRECT,pins.verify(owner,receipt.id(),"1234"));
            assertEquals(CardPinService.Result.VERIFIED,pins.verify(owner,receipt.id(),"4321"));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->pins.authorizeReset(admin,owner,receipt.id())).getStatusCode().value());
            var date=java.time.LocalDate.of(2026,1,1);
            assertEquals(404,assertThrows(ResponseStatusException.class,()->purchases.purchase(other,receipt.id(),BigDecimal.ONE,"foreign","4321",date)).getStatusCode().value());
            assertEquals(DebitCardPurchaseService.Status.INCORRECT_PIN,purchases.purchase(owner,receipt.id(),BigDecimal.ONE,"wrong","1234",date).status());
            assertEquals(1,jdbc.queryForObject("SELECT failed_pin_attempts FROM bank_cards WHERE id=?",Integer.class,receipt.id()));
            assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(s->{
                purchases.purchase(owner,receipt.id(),new BigDecimal("100"),"rollback-purchase","4321",date);
                throw new IllegalStateException("rollback");
            }));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM debit_card_purchases WHERE card_id=?",Long.class,receipt.id()));
            assertEquals(new BigDecimal("2000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            var purchaseGate=new CyclicBarrier(2);
            Callable<DebitCardPurchaseService.Receipt> buy=()->{
                purchaseGate.await(10,TimeUnit.SECONDS);
                return purchases.purchase(owner,receipt.id(),new BigDecimal("1000"),"same-purchase","4321",date);
            };
            var buy1=pool.submit(buy);var buy2=pool.submit(buy);
            var paid=buy1.get(30,TimeUnit.SECONDS);
            assertEquals(paid,buy2.get(30,TimeUnit.SECONDS));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE recipient_user_id=? AND event_type='LEDGER_POSTED' AND resource_id=? AND status='PENDING'",Long.class,owner,paid.transactionId()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE recipient_user_id=?",Long.class,owner));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='LEDGER_POSTED' AND resource_type='TRANSACTION' AND resource_id=?",Long.class,owner,paid.transactionId()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='CARD_ISSUED' AND resource_type='CARD' AND resource_id=?",Long.class,admin,receipt.id()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='LEDGER_POSTED'",Long.class,owner));
            assertEquals(DebitCardPurchaseService.Status.PAID,paid.status());
            assertEquals(new BigDecimal("1000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,paid.transactionId()));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->purchases.purchase(owner,receipt.id(),new BigDecimal("1001"),"insufficient","4321",date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->purchases.purchase(owner,receipt.id(),new BigDecimal("1001"),"same-purchase","4321",date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->purchases.purchase(owner,receipt.id(),new BigDecimal("4001"),"daily","4321",date)).getStatusCode().value());
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM debit_card_purchases WHERE card_id=?",Long.class,receipt.id()));
            pins.authorizeReset(admin,owner,creditCard.id());
            pins.activate(owner,creditCard.id(),"5678");
            assertEquals(404,assertThrows(ResponseStatusException.class,()->creditPurchases.purchase(other,creditCard.id(),BigDecimal.ONE,"foreign","5678",date)).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(s->{
                creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("100"),"rollback","5678",date);
                throw new IllegalStateException("rollback");
            }));
            assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,creditCard.id()));
            var creditGate=new CyclicBarrier(2);
            Callable<CreditCardPurchaseService.Receipt> creditBuy=()->{
                creditGate.await(10,TimeUnit.SECONDS);
                return creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("5000"),"same-credit","5678",date);
            };
            var credit1=pool.submit(creditBuy);var credit2=pool.submit(creditBuy);
            var creditPaid=credit1.get(30,TimeUnit.SECONDS);
            assertEquals(creditPaid,credit2.get(30,TimeUnit.SECONDS));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='CREDIT_PURCHASE' AND resource_id=?",Long.class,owner,creditPaid.purchaseId()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='CARD_PIN_BLOCKED' AND resource_id=?",Long.class,owner,receipt.id()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='CARD_RESET_AUTHORIZED' AND resource_id=?",Long.class,admin,receipt.id()));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='CARD_ACTIVATED' AND resource_id=?",Long.class,owner,receipt.id()));
            assertEquals(CreditCardPurchaseService.Status.PAID,creditPaid.status());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->creditPurchases.purchase(owner,creditCard.id(),BigDecimal.ONE,"daily-credit","5678",date)).getStatusCode().value());
            for(int day=1;day<=4;day++)creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("5000"),"credit-"+day,"5678",date.plusDays(day));
            assertEquals(new BigDecimal("25000.00"),jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,creditCard.id()));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->creditPurchases.purchase(owner,creditCard.id(),BigDecimal.ONE,"over-credit","5678",date.plusDays(5))).getStatusCode().value());
            assertEquals(5L,jdbc.queryForObject("SELECT COUNT(*) FROM credit_card_purchases WHERE card_id=?",Long.class,creditCard.id()));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->repayments.repay(other,creditCard.id(),BigDecimal.ONE,"foreign",date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->repayments.repay(owner,creditCard.id(),new BigDecimal("1001"),"insufficient",date)).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->new TransactionTemplate(manager).executeWithoutResult(s->{
                repayments.repay(owner,creditCard.id(),new BigDecimal("100"),"rollback",date);
                throw new IllegalStateException("rollback");
            }));
            assertEquals(new BigDecimal("25000.00"),jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,creditCard.id()));
            pins.block(owner,creditCard.id());
            var repayGate=new CyclicBarrier(2);
            Callable<CreditCardRepaymentService.Receipt> repay=()->{
                repayGate.await(10,TimeUnit.SECONDS);
                return repayments.repay(owner,creditCard.id(),new BigDecimal("500"),"same-repay",date);
            };
            var repay1=pool.submit(repay);var repay2=pool.submit(repay);
            var repayment=repay1.get(30,TimeUnit.SECONDS);
            assertEquals(repayment,repay2.get(30,TimeUnit.SECONDS));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='LEDGER_POSTED' AND resource_id=?",Long.class,owner,repayment.transactionId()));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='LEDGER_POSTED'",Long.class,owner));
            assertEquals(new BigDecimal("24500.00"),jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,creditCard.id()));
            assertEquals(new BigDecimal("500.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,repayment.transactionId()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM credit_card_repayments WHERE card_id=?",Long.class,creditCard.id()));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->repayments.repay(owner,creditCard.id(),new BigDecimal("501"),"same-repay",date)).getStatusCode().value());
            pins.authorizeReset(admin,owner,creditCard.id());
            pins.activate(owner,creditCard.id(),"5678");
            creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("500"),"restored-credit","5678",date.plusDays(5));
            assertEquals(new BigDecimal("0.00"),queries.details(owner,creditCard.id()).availableCredit());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->queries.details(other,creditCard.id())).getStatusCode().value());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->queries.history(other,creditCard.id(),date,date.plusDays(5),0,20)).getStatusCode().value());
            var history=queries.history(owner,creditCard.id(),date,date.plusDays(5),0,20);
            assertEquals(7,history.size());
            assertTrue(reconciliation.differences(creditCard.id()-1,100).stream().noneMatch(d->d.cardId()==creditCard.id()));
            jdbc.update("UPDATE bank_cards SET outstanding=24999 WHERE id=?",creditCard.id());
            assertTrue(reconciliation.differences(creditCard.id()-1,100).stream().anyMatch(d->d.cardId()==creditCard.id()));
            jdbc.update("UPDATE bank_cards SET outstanding=25000 WHERE id=?",creditCard.id());
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT journal_id FROM credit_card_accounting_entries GROUP BY journal_id HAVING SUM(signed_amount)<>0) unbalanced",Long.class));
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("UPDATE credit_card_accounting SET amount=amount WHERE purchase_id=?",creditPaid.purchaseId()));
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("DELETE FROM credit_card_accounting WHERE purchase_id=?",creditPaid.purchaseId()));
            assertEquals("CREDIT_PURCHASE",history.getFirst().type());
            assertEquals(1,history.stream().filter(e->e.type().equals("CREDIT_REPAYMENT")).count());
            assertEquals(history.subList(2,4),queries.history(owner,creditCard.id(),date,date.plusDays(5),1,2));
            assertEquals(1,queries.history(owner,receipt.id(),date,date,0,20).size());
            assertEquals(400,assertThrows(ResponseStatusException.class,()->queries.history(owner,creditCard.id(),date,date,0,101)).getStatusCode().value());
            var mixedGate=new CyclicBarrier(2);
            var mixedRepay=pool.submit(()->{
                mixedGate.await(10,TimeUnit.SECONDS);
                return repayments.repay(owner,creditCard.id(),new BigDecimal("200"),"mixed-repay",date.plusDays(6));
            });
            var mixedBuy=pool.submit(()->{
                mixedGate.await(10,TimeUnit.SECONDS);
                try{
                    creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("200"),"mixed-buy","5678",date.plusDays(6));
                    return true;
                }catch(ResponseStatusException e){assertEquals(409,e.getStatusCode().value());return false;}
            });
            mixedRepay.get(30,TimeUnit.SECONDS);
            boolean bought=mixedBuy.get(30,TimeUnit.SECONDS);
            assertEquals(new BigDecimal(bought?"25000.00":"24800.00"),queries.details(owner,creditCard.id()).outstanding());
            assertTrue(reconciliation.differences(creditCard.id()-1,100).stream().noneMatch(d->d.cardId()==creditCard.id()));
            // Restore full credit utilization through a normal purchase if the racing purchase was declined.
            if(!bought)creditPurchases.purchase(owner,creditCard.id(),new BigDecimal("200"),"mixed-retry","5678",date.plusDays(6));
            var debitGate=new CyclicBarrier(2);
            Callable<Integer> debitRace=()->{
                debitGate.await(10,TimeUnit.SECONDS);
                try{
                    purchases.purchase(owner,receipt.id(),new BigDecimal("200"),UUID.randomUUID().toString(),"4321",date.plusDays(6));
                    return 200;
                }catch(ResponseStatusException e){return e.getStatusCode().value();}
            };
            var debit1=pool.submit(debitRace);var debit2=pool.submit(debitRace);
            assertEquals(java.util.Set.of(200,409),java.util.Set.of(debit1.get(30,TimeUnit.SECONDS),debit2.get(30,TimeUnit.SECONDS)));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM debit_card_purchases WHERE card_id=?",Long.class,receipt.id()));
            assertEquals(new BigDecimal("25000.00"),jdbc.queryForObject("SELECT outstanding FROM bank_cards WHERE id=?",BigDecimal.class,creditCard.id()));
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
        } finally {
            pool.shutdownNow();pool.awaitTermination(30,TimeUnit.SECONDS);
            // Committed append-only accounting fixtures remain in the disposable MySQL test database.
            if(jdbc.queryForObject("SELECT COUNT(*) FROM credit_card_accounting j JOIN credit_card_purchases p ON p.id=j.purchase_id JOIN bank_cards b ON b.id=p.card_id WHERE b.account_id=?",Long.class,account)==0){
            jdbc.update("DELETE p FROM credit_card_repayments p JOIN bank_cards b ON b.id=p.card_id WHERE b.account_id=?",account);
            jdbc.update("DELETE p FROM credit_card_purchases p JOIN bank_cards b ON b.id=p.card_id WHERE b.account_id=?",account);
            jdbc.update("DELETE p FROM debit_card_purchases p JOIN bank_cards b ON b.id=p.card_id WHERE b.account_id=?",account);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",owner);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",owner);
            jdbc.update("DELETE FROM card_issuance_requests WHERE admin_id=?",admin);
            jdbc.update("DELETE FROM bank_cards WHERE account_id=?",account);
            jdbc.update("DELETE FROM bank_accounts WHERE id=?",account);
            jdbc.update("DELETE FROM customers WHERE id=?",customer);
            jdbc.update("DELETE FROM bank_users WHERE id IN (?,?,?)",admin,owner,other);
            }
        }
    }
}
