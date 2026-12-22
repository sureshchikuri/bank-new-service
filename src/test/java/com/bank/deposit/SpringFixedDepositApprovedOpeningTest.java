package com.bank.deposit;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.util.UUID;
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
@SpringBootTest(classes=SpringFixedDepositApprovedOpeningTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringFixedDepositApprovedOpeningTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import({LedgerService.class,FixedDepositOpeningService.class,FixedDepositOpeningRequests.class,FixedDepositFundingValidation.class,ApprovedFixedDepositRateService.class})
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
