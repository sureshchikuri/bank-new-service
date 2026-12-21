package com.bank.cheque;

import com.bank.account.BankAccount;
import com.bank.customer.Customer;
import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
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
@SpringBootTest(classes=SpringChequeSettlementTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringChequeSettlementTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import({LedgerService.class,ChequeSettlementService.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired ChequeSettlementService service;
    @Test void concurrentClearancePostsOnceAndInsufficientFundsLeaveChequePresented() throws Exception {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=Executors.newFixedThreadPool(2);
        try{
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
            jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,balance) VALUES (?,?,'SAVINGS',100.00)",customer,number);
            long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
            jdbc.update("INSERT INTO cheque_books(account_id,status,leaf_count) VALUES (?,'ISSUED',2)",account);
            long book=jdbc.queryForObject("SELECT id FROM cheque_books WHERE account_id=?",Long.class,account);
            long cheque=cheque(book),other=cheque(book);
            var start=new CountDownLatch(1);
            Callable<Long> clear=()->{if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("start timeout");return service.clear(user,cheque,new BigDecimal("80.00")).transactionId();};
            var a=pool.submit(clear);var b=pool.submit(clear);start.countDown();
            Long tx=a.get(30,TimeUnit.SECONDS);
            assertEquals(tx,b.get(30,TimeUnit.SECONDS));
            assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals("CLEARED",jdbc.queryForObject("SELECT status FROM cheques WHERE id=?",String.class,cheque));
            assertEquals(tx,jdbc.queryForObject("SELECT settlement_transaction_id FROM cheques WHERE id=?",Long.class,cheque));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,tx));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,tx).signum());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->service.clear(user,other,new BigDecimal("30.00"))).getStatusCode().value());
            assertEquals("PRESENTED",jdbc.queryForObject("SELECT status FROM cheques WHERE id=?",String.class,other));
            assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
        }finally{
            pool.shutdownNow();pool.awaitTermination(30,TimeUnit.SECONDS);
            jdbc.update("DELETE q FROM cheques q JOIN cheque_books b ON q.book_id=b.id JOIN bank_accounts a ON b.account_id=a.id JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?",user);
            jdbc.update("DELETE b FROM cheque_books b JOIN bank_accounts a ON b.account_id=a.id JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?",user);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
    private long cheque(long book){
        String number=UUID.randomUUID().toString().replace("-","").substring(0,20);
        jdbc.update("INSERT INTO cheques(book_id,cheque_number,status) VALUES (?,?,'PRESENTED')",book,number);
        return jdbc.queryForObject("SELECT id FROM cheques WHERE cheque_number=?",Long.class,number);
    }
}
