package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositFundingLockTest {
    @Test void competingFundingChecksObserveCommittedBalance() throws Exception {
        var ds=new DriverManagerDataSource(System.getenv("BANK_TEST_DB_URL"),
            System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=Executors.newFixedThreadPool(2);
        var locked=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
            jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',1500.00)",customer,number);
            long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
            var opening=LocalDate.of(2090,1,1);
            var maturity=opening.plusDays(30);
            var principal=new BigDecimal("1000.00");
            var rates=mock(ApprovedFixedDepositRateService.class);
            when(rates.quote(principal,opening,maturity)).thenReturn(new ApprovedFixedDepositRateService.Quote(1,"test",new BigDecimal("4.1250")));
            var service=new FixedDepositFundingValidation(jdbc,rates);
            var first=pool.submit(()->tx.executeWithoutResult(s->{
                service.lockAndValidate(user,account,principal,opening,maturity);
                locked.countDown();
                await(release);
                // Simulate a competing debit; this is not the production FD posting path.
                assertEquals(1,jdbc.update("UPDATE bank_accounts SET balance=balance-? WHERE id=?",principal,account));
            }));
            await(locked);
            var started=new CountDownLatch(1);
            var second=pool.submit(()->{
                started.countDown();
                return assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->
                    service.lockAndValidate(user,account,principal,opening,maturity))).getStatusCode().value();
            });
            await(started);
            try {
                assertThrows(TimeoutException.class,()->second.get(300,TimeUnit.MILLISECONDS));
            } finally { release.countDown(); }
            first.get(30,TimeUnit.SECONDS);
            assertEquals(409,second.get(30,TimeUnit.SECONDS).intValue());
            assertEquals(new BigDecimal("500.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
        } finally {
            release.countDown();
            pool.shutdownNow();
            if(!pool.awaitTermination(30,TimeUnit.SECONDS))throw new IllegalStateException("Workers did not terminate");
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
    private static void await(CountDownLatch latch) {
        try { if(!latch.await(10,TimeUnit.SECONDS))throw new IllegalStateException("Latch timeout"); }
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
    }
}
