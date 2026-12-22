package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositOpeningRequestsTest {
    @Test void reservesOnceAndRejectsConflictingPayloads() {
        var ds=new DriverManagerDataSource(System.getenv("BANK_TEST_DB_URL"),
            System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var service=new FixedDepositOpeningRequests(jdbc);
        tx.executeWithoutResult(status->{
            try {
                long owner=user(jdbc), other=user(jdbc);
                jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",owner);
                long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,owner);
                String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
                jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',2000.00)",customer,number);
                long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
                var opening=LocalDate.of(2090,1,1);
                var amount=new BigDecimal("1000.00");
                var first=service.reserve(owner,"Key-1",account,amount,30,opening);
                assertNull(first.fixedDepositId());
                assertEquals(first,service.reserve(owner,"Key-1",account,new BigDecimal("1000"),30,opening));
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.reserve(owner,"Key-1",account,new BigDecimal("1001"),30,opening)).getStatusCode().value());
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.reserve(owner,"Key-1",account,amount,31,opening)).getStatusCode().value());
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.reserve(other,"Key-1",account,amount,30,opening)).getStatusCode().value());

                String fundingKey=UUID.randomUUID().toString();
                jdbc.update("INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) VALUES (?,?,?)",owner,fundingKey,"a".repeat(64));
                long funding=jdbc.queryForObject("SELECT id FROM transaction_requests WHERE user_id=? AND idempotency_key=?",Long.class,owner,fundingKey);
                jdbc.update("INSERT INTO fixed_deposits(account_id,principal,annual_rate,opened_on,matures_on,funding_transaction_id) VALUES (?,?,?,?,?,?)",account,amount,new BigDecimal("4.1250"),opening,opening.plusDays(30),funding);
                long deposit=jdbc.queryForObject("SELECT id FROM fixed_deposits WHERE funding_transaction_id=?",Long.class,funding);
                assertThrows(IllegalStateException.class,()->service.complete(other,first.id(),deposit));
                assertNull(service.reserve(owner,"Key-1",account,amount,30,opening).fixedDepositId());
                service.complete(owner,first.id(),deposit);
                var replay=service.reserve(owner,"Key-1",account,amount,30,opening.plusDays(1));
                assertEquals(first.id(),replay.id());
                assertEquals(deposit,replay.fixedDepositId().longValue());
                assertThrows(IllegalStateException.class,()->service.complete(owner,first.id(),deposit));
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.reserve(owner,"Key-1",account,amount,31,opening)).getStatusCode().value());
                assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposits WHERE account_id=?",Integer.class,account).intValue());
                assertNotEquals(first.id(),service.reserve(owner,"key-1",account,amount,30,opening).id());
                assertEquals(2,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_opening_requests WHERE user_id=?",Integer.class,owner).intValue());
                assertEquals(new BigDecimal("2000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            } finally { status.setRollbackOnly(); }
        });
    }
    private long user(JdbcTemplate jdbc) {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
}
