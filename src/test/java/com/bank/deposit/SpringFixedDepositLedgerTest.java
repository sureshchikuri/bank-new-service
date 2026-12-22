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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringFixedDepositLedgerTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringFixedDepositLedgerTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import(LedgerService.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired LedgerService ledger;
    @Autowired PlatformTransactionManager manager;

    @Test void fundingPostsOnceAndRollsBackOnFailure(){
        var tx=new TransactionTemplate(manager);
        long user=user(),other=user();
        try {
            long account=account(user);
            account(other);
            var amount=new BigDecimal("1000.00");
            assertThrows(IllegalTransactionStateException.class,()->ledger.fundFixedDeposit(user,account,amount,"outside"));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->tx.execute(s->ledger.fundFixedDeposit(other,account,amount,"foreign"))).getStatusCode().value());
            assertEquals(403,assertThrows(ResponseStatusException.class,()->ledger.execute(user,LedgerService.Operation.WITHDRAW,account,null,amount,"cash")).getStatusCode().value());
            var receipt=tx.execute(s->ledger.fundFixedDeposit(user,account,amount,"funding"));
            assertNotNull(receipt);
            assertEquals(receipt,tx.execute(s->ledger.fundFixedDeposit(user,account,amount,"funding")));
            assertEquals(new BigDecimal("1000.00"),balance(account));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,receipt.transactionId()));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,receipt.transactionId()).signum());
            assertEquals(new BigDecimal("-1000.00"),jdbc.queryForObject("SELECT amount FROM ledger_entries WHERE transaction_id=? AND account_id=?",BigDecimal.class,receipt.transactionId(),account));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->tx.execute(s->ledger.fundFixedDeposit(user,account,new BigDecimal("1001.00"),"insufficient"))).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                ledger.fundFixedDeposit(user,account,new BigDecimal("500.00"),"rollback");
                throw new IllegalStateException("Simulated deposit creation failure");
            }));
            assertEquals(new BigDecimal("1000.00"),balance(account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",Long.class,user));
        } finally {
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
        }
    }
    @Test void payoutPostsOnceAndRollsBackOnFailure(){
        var tx=new TransactionTemplate(manager);
        long user=user(),other=user();
        try {
            long account=account(user);
            account(other);
            var amount=new BigDecimal("1082.43");
            assertThrows(IllegalTransactionStateException.class,()->ledger.payFixedDeposit(user,account,amount,"outside"));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->tx.execute(s->ledger.payFixedDeposit(other,account,amount,"foreign"))).getStatusCode().value());
            assertEquals(403,assertThrows(ResponseStatusException.class,()->ledger.execute(user,LedgerService.Operation.DEPOSIT,account,null,amount,"cash")).getStatusCode().value());
            var receipt=tx.execute(s->ledger.payFixedDeposit(user,account,amount,"payout"));
            assertNotNull(receipt);
            assertEquals(receipt,tx.execute(s->ledger.payFixedDeposit(user,account,amount,"payout")));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->tx.execute(s->ledger.fundFixedDeposit(user,account,amount,"payout"))).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->tx.execute(s->ledger.payFixedDeposit(user,account,new BigDecimal("1082.44"),"payout"))).getStatusCode().value());
            assertEquals(new BigDecimal("3082.43"),balance(account));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,receipt.transactionId()));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,receipt.transactionId()).signum());
            assertEquals(amount,jdbc.queryForObject("SELECT amount FROM ledger_entries WHERE transaction_id=? AND account_id=?",BigDecimal.class,receipt.transactionId(),account));
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                ledger.payFixedDeposit(user,account,amount,"rollback");
                throw new IllegalStateException("Simulated settlement failure");
            }));
            assertEquals(new BigDecimal("3082.43"),balance(account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",Long.class,user));
        } finally {
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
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
