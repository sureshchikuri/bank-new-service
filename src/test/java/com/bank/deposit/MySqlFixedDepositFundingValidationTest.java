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
class MySqlFixedDepositFundingValidationTest {
    @Test void validatesOwnedAccountAndApprovedRateWithoutMovingMoney() {
        var ds=new DriverManagerDataSource(System.getenv("BANK_TEST_DB_URL"),
            System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var service=new FixedDepositFundingValidation(jdbc,new ApprovedFixedDepositRateService(jdbc));
        tx.executeWithoutResult(status->{
            try {
                long owner=user(jdbc,"CUSTOMER"), other=user(jdbc,"CUSTOMER"), admin=user(jdbc,"ADMIN");
                jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",owner);
                long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,owner);
                String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
                jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,balance) VALUES (?,?,'SAVINGS',1000.00)",customer,number);
                long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
                var opening=LocalDate.of(2096,1,1);
                var maturity=opening.plusDays(30);
                var principal=new BigDecimal("1000.00");
                String version=UUID.randomUUID().toString();
                jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,opening,opening.plusDays(1));
                long card=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
                jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,4.1250)",card);
                assertThrows(IllegalStateException.class,()->service.lockAndValidate(owner,account,principal,opening,maturity));
                jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,card);
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.lockAndValidate(other,account,principal,opening,maturity)).getStatusCode().value());
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.lockAndValidate(owner,account,new BigDecimal("1000.01"),opening,maturity)).getStatusCode().value());
                jdbc.update("UPDATE bank_accounts SET status='FROZEN' WHERE id=?",account);
                assertEquals(404,assertThrows(ResponseStatusException.class,()->service.lockAndValidate(owner,account,principal,opening,maturity)).getStatusCode().value());
                jdbc.update("UPDATE bank_accounts SET status='ACTIVE' WHERE id=?",account);
                var funding=service.lockAndValidate(owner,account,principal,opening,maturity);
                assertEquals(account,funding.accountId());
                assertEquals(principal,funding.availableBalance());
                assertEquals(card,funding.quote().rateCardId());
                assertEquals(new BigDecimal("4.1250"),funding.quote().annualRate());
                assertEquals(principal,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            } finally { status.setRollbackOnly(); }
        });
    }
    private long user(JdbcTemplate jdbc,String role) {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,?)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
}
