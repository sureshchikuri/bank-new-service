package com.bank.deposit;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringFixedDepositApprovedOpeningTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringFixedDepositApprovedOpeningTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import({LedgerService.class,FixedDepositOpeningService.class,FixedDepositOpeningRequests.class,FixedDepositFundingValidation.class,ApprovedFixedDepositRateService.class,FixedDepositMaturityService.class,ApprovedFixedDepositPrematurePolicy.class,FixedDepositPrematureClosureService.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired FixedDepositOpeningService opening;

    @Test void opensOnceAndRejectsInvalidFunding(){
        long user=user(),other=user();
        try {
            long account=account(user);
            account(other);
            var date=java.time.LocalDate.of(2198,1,1);
            var amount=new BigDecimal("1500.00");
            assertThrows(IllegalStateException.class,()->opening.open(user,account,amount,30,"opening",date));
            assertEquals(new BigDecimal("2000.00"),balance(account));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=?",Long.class,user));
            // Approved fixtures are immutable and remain only in the disposable CI database.
            String adminEmail=UUID.randomUUID()+"@example.invalid";
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",adminEmail,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,adminEmail);
            String version=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,date,date.plusDays(1));
            long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
            jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,5.1250)",card);
            assertThrows(IllegalStateException.class,()->opening.open(user,account,amount,30,"opening",date));
            jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
            long id=opening.open(user,account,amount,30,"opening",date);
            assertEquals(card,jdbc.queryForObject("SELECT rate_card_id FROM fixed_deposits WHERE id=?",Long.class,id).longValue());
            assertEquals(id,opening.open(user,account,amount,30,"opening",date.plusDays(1)));
            assertEquals(new BigDecimal("500.00"),balance(account));
            assertEquals(new BigDecimal("5.1250"),jdbc.queryForObject("SELECT annual_rate FROM fixed_deposits WHERE id=?",BigDecimal.class,id));
            assertEquals(date.plusDays(30),jdbc.queryForObject("SELECT matures_on FROM fixed_deposits WHERE id=?",java.time.LocalDate.class,id));
            assertEquals(id,jdbc.queryForObject("SELECT fixed_deposit_id FROM fixed_deposit_opening_requests WHERE user_id=?",Long.class,user).longValue());
            long funding=jdbc.queryForObject("SELECT funding_transaction_id FROM fixed_deposits WHERE id=?",Long.class,id);
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,funding));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,funding).signum());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->opening.open(user,account,amount,31,"opening",date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->opening.open(user,account,amount,30,"insufficient",date)).getStatusCode().value());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->opening.open(other,account,amount,30,"foreign",date)).getStatusCode().value());
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposits WHERE account_id=?",Long.class,account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=?",Long.class,user));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(new BigDecimal("500.00"),balance(account));
        } finally {
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM fixed_deposits WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
        }
    }
    @Test void concurrentOpeningPreventsDuplicatesAndOverdraw() throws Exception {
        long replayUser=user(), competingUser=user();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            long replayAccount=account(replayUser), competingAccount=account(competingUser);
            var date=java.time.LocalDate.of(2199,1,1);
            var amount=new BigDecimal("1500.00");
            String adminEmail=UUID.randomUUID()+"@example.invalid";
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",adminEmail,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,adminEmail);
            String version=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,date,date.plusDays(1));
            long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
            jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,5.1250)",card);
            jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
            var gate=new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Long> replay=()->{
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return opening.open(replayUser,replayAccount,amount,30,"same",date);
            };
            var first=pool.submit(replay);
            var second=pool.submit(replay);
            assertEquals(first.get(30,java.util.concurrent.TimeUnit.SECONDS),second.get(30,java.util.concurrent.TimeUnit.SECONDS));
            var a=pool.submit(()->compete(competingUser,competingAccount,amount,date,"first",gate));
            var b=pool.submit(()->compete(competingUser,competingAccount,amount,date,"second",gate));
            var outcomes=java.util.List.of(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,outcomes.stream().filter(x->x==201).count());
            assertEquals(1,outcomes.stream().filter(x->x==409).count());
            for(long id:new long[]{replayUser,competingUser}){
                assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=? AND fixed_deposit_id IS NOT NULL",Long.class,id));
                assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=?",Long.class,id));
                assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,id));
                assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",Long.class,id));
            }
            for(long account:new long[]{replayAccount,competingAccount}){
                assertEquals(new BigDecimal("500.00"),balance(account));
                assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposits WHERE account_id=?",Long.class,account));
            }
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS))
                throw new IllegalStateException("Opening workers did not terminate");
            for(long id:new long[]{replayUser,competingUser}){
                jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM fixed_deposits WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
        }
    }
    private int compete(long user,long account,BigDecimal amount,java.time.LocalDate date,String key,
            java.util.concurrent.CyclicBarrier gate) throws Exception {
        gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
        try {
            opening.open(user,account,amount,30,key,date);
            return 201;
        } catch(ResponseStatusException e){
            return e.getStatusCode().value();
        }
    }
    @Autowired FixedDepositMaturityService maturity;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;
    @Test void maturitySettlesAtomicallyAndReplays(){
        long user=user(),other=user();
        try {
            long account=account(user);
            account(other);
            var date=java.time.LocalDate.of(2200,1,1);
            String adminEmail=UUID.randomUUID()+"@example.invalid";
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",adminEmail,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,adminEmail);
            String version=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,date,date.plusDays(1));
            long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
            jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,366,8.0000)",card);
            jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
            long id=opening.open(user,account,new BigDecimal("1000.00"),365,"maturity",date);
            var due=date.plusDays(365);
            assertEquals(409,assertThrows(ResponseStatusException.class,()->maturity.settle(user,id,due.minusDays(1))).getStatusCode().value());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->maturity.settle(other,id,due)).getStatusCode().value());
            var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                maturity.settle(user,id,due);
                throw new IllegalStateException("Simulated settlement rollback");
            }));
            assertEquals(new BigDecimal("1000.00"),balance(account));
            assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,id));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            var receipt=maturity.settle(user,id,due);
            assertEquals(new BigDecimal("1082.43"),receipt.amount());
            assertEquals(receipt,maturity.settle(user,id,due.plusDays(5)));
            assertEquals(new BigDecimal("2082.43"),balance(account));
            assertEquals("REDEEMED",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,id));
            assertEquals(receipt.transactionId(),jdbc.queryForObject("SELECT payout_transaction_id FROM fixed_deposits WHERE id=?",Long.class,id).longValue());
            assertEquals(receipt.amount(),jdbc.queryForObject("SELECT payout_amount FROM fixed_deposits WHERE id=?",BigDecimal.class,id));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,receipt.transactionId()));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,receipt.transactionId()).signum());
        } finally {
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM fixed_deposits WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
        }
    }
    @Autowired FixedDepositPrematureClosureService premature;
    @Test void prematureClosureUsesApprovedTermsAndCannotPayTwice() throws Exception {
        long user=user(),other=user();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            long account=account(user);
            account(other);
            var date=java.time.LocalDate.of(2201,1,1);
            String email=UUID.randomUUID()+"@example.invalid",version=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
            jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive,premature_penalty_points) VALUES (?,?,?,1.0000)",version,date,date.plusDays(1));
            long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
            jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,365,5.0000),(?,366,730,8.0000)",card,card);
            jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
            long id=opening.open(user,account,new BigDecimal("1000.00"),730,"early",date);
            var closure=date.plusYears(1);
            assertEquals(404,assertThrows(ResponseStatusException.class,()->premature.close(other,id,closure)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->premature.close(user,id,date.plusDays(730))).getStatusCode().value());
            var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                premature.close(user,id,closure);
                throw new IllegalStateException("Simulated closure rollback");
            }));
            assertEquals(new BigDecimal("1000.00"),balance(account));
            assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,id));
            var gate=new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<FixedDepositPrematureClosureService.Receipt> task=()->{
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return premature.close(user,id,closure);
            };
            var first=pool.submit(task);
            var second=pool.submit(task);
            var receipt=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(receipt,second.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(new BigDecimal("1040.60"),receipt.amount());
            assertEquals(new BigDecimal("2040.60"),balance(account));
            assertEquals("CLOSED_EARLY",jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,id));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->maturity.settle(user,id,date.plusDays(730))).getStatusCode().value());
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,receipt.transactionId()));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,receipt.transactionId()).signum());
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS))
                throw new IllegalStateException("Closure workers did not terminate");
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM fixed_deposits WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
        }
    }
    @Test void competingMaturityAndEarlyClosurePostOnlyOnePayout() throws Exception {
        long user=user();
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            long account=account(user);
            var date=java.time.LocalDate.of(2202,1,1);
            String email=UUID.randomUUID()+"@example.invalid",version=UUID.randomUUID().toString();
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
            jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive,premature_penalty_points) VALUES (?,?,?,1.0000)",version,date,date.plusDays(1));
            long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
            jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,730,8.0000)",card);
            jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
            long id=opening.open(user,account,new BigDecimal("1000.00"),730,"race",date);
            var due=date.plusDays(730);
            var gate=new java.util.concurrent.CyclicBarrier(2);
            var first=pool.submit(()->{
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                try {maturity.settle(user,id,due);return 200;}
                catch(ResponseStatusException e){return e.getStatusCode().value();}
            });
            var second=pool.submit(()->{
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                try {premature.close(user,id,due.minusDays(1));return 200;}
                catch(ResponseStatusException e){return e.getStatusCode().value();}
            });
            var outcomes=java.util.List.of(first.get(30,java.util.concurrent.TimeUnit.SECONDS),second.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(1,outcomes.stream().filter(x->x==200).count());
            assertEquals(1,outcomes.stream().filter(x->x==409).count());
            String status=jdbc.queryForObject("SELECT status FROM fixed_deposits WHERE id=?",String.class,id);
            assertTrue(java.util.Set.of("REDEEMED","CLOSED_EARLY").contains(status));
            BigDecimal payout=jdbc.queryForObject("SELECT payout_amount FROM fixed_deposits WHERE id=?",BigDecimal.class,id);
            assertEquals(new BigDecimal("1000.00").add(payout),balance(account));
            long posting=jdbc.queryForObject("SELECT payout_transaction_id FROM fixed_deposits WHERE id=?",Long.class,id);
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,posting));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,posting).signum());
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS))
                throw new IllegalStateException("Settlement workers did not terminate");
            jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM fixed_deposits WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON c.id=a.customer_id WHERE c.user_id=?)",user);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
    private BigDecimal balance(long account){
        return jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account);
    }
    private long user(){
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    private long account(long user){
        jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
        long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
        String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',2000.00)",customer,number);
        return jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
    }
}
