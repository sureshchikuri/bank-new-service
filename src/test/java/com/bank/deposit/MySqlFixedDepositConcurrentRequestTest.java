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
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositConcurrentRequestTest {
    @Test void simultaneousRequestsReuseCommittedReservation() throws Exception {
        var ds=new DriverManagerDataSource(System.getenv("BANK_TEST_DB_URL"),
            System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.setTimeout(30);
        var service=new FixedDepositOpeningRequests(jdbc);
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=Executors.newFixedThreadPool(2);
        var gate=new CyclicBarrier(2);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
            jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',2000.00)",customer,number);
            long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
            var opening=LocalDate.of(2090,1,1);
            var amount=new BigDecimal("1000.00");
            Callable<FixedDepositOpeningRequests.Reservation> request=()->{
                gate.await(10,TimeUnit.SECONDS);
                return tx.execute(status->service.reserve(user,"concurrent-key",account,amount,30,opening));
            };
            var first=pool.submit(request);
            var second=pool.submit(request);
            var a=first.get(40,TimeUnit.SECONDS);
            var b=second.get(40,TimeUnit.SECONDS);
            assertNotNull(a);
            assertEquals(a,b);
            assertNull(a.fixedDepositId());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=?",Integer.class,user).intValue());
            assertEquals(new BigDecimal("2000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(40,TimeUnit.SECONDS))throw new IllegalStateException("Workers did not terminate");
            jdbc.update("DELETE FROM fixed_deposit_opening_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
}
