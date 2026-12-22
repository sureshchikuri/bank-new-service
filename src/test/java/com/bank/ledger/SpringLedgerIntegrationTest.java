package com.bank.ledger;

import com.bank.account.BankAccount;
import com.bank.customer.Customer;
import jakarta.persistence.EntityManagerFactory;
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
@SpringBootTest(classes=SpringLedgerIntegrationTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringLedgerIntegrationTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses={BankAccount.class,Customer.class,LedgerEntry.class})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import(LedgerService.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired LedgerService service;
    @Autowired JdbcTemplate jdbc;
    @Test void frozenDestinationRollsBackSourceDebit(){
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            long source=account(customer,"ACTIVE","100.00");
            long target=account(customer,"FROZEN","0.00");
            var error=assertThrows(ResponseStatusException.class,()->service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("25.00"),"rollback"));
            assertEquals(409,error.getStatusCode().value());
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,source));
            assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
        } finally {
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
    private long account(long customer,String status,String amount){
        String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS',?,?)",customer,number,status,new BigDecimal(amount));
        return jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
    }

    @Test void concurrentTransfersCannotOverdrawAndReplayIsSafe() throws Exception {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            long source=account(customer,"ACTIVE","100.00");
            long target=account(customer,"ACTIVE","0.00");
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.function.Function<String,java.util.concurrent.Callable<Long>> transfer=key->()->{
                if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("start timeout");
                try{return service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("80.00"),key).transactionId();}
                catch(ResponseStatusException ex){assertEquals(409,ex.getStatusCode().value());return null;}
            };
            var first=pool.submit(transfer.apply("first"));
            var second=pool.submit(transfer.apply("second"));
            start.countDown();
            Long a=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
            Long b=second.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertTrue((a==null) != (b==null));
            Long winner=a!=null?a:b;
            assertEquals(winner,service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("80.00"),a!=null?"first":"second").transactionId());
            assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,source));
            assertEquals(new BigDecimal("80.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,winner));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,winner).signum());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
}
