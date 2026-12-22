package com.bank.loan;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlApprovedLoanPolicyTest {
    @Test void approvedPolicyEnforcesLimitsAndCannotBeChanged() throws Exception {
        String url=System.getenv("BANK_TEST_DB_URL"),user=System.getenv("BANK_TEST_DB_USER"),password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)){
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                var service=new ApprovedLoanPolicyService(jdbc);
                var date=LocalDate.of(2196,1,1);
                var amount=new BigDecimal("100000");
                String email=UUID.randomUUID()+"@example.invalid",version=UUID.randomUUID().toString();
                jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
                long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
                jdbc.update("""
                    INSERT INTO loan_product_policies(policy_version,loan_type,minimum_principal,maximum_principal,
                    minimum_months,maximum_months,annual_rate,effective_from,effective_until_exclusive)
                    VALUES (?,'HOME',10000,1000000,12,240,8.1250,?,?)
                    """,version,date,date.plusDays(1));
                long id=jdbc.queryForObject("SELECT id FROM loan_product_policies WHERE policy_version=?",Long.class,version);
                assertThrows(IllegalStateException.class,()->service.quote(Loan.Type.HOME,amount,120,date));
                jdbc.update("UPDATE loan_product_policies SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,id);
                var quote=service.quote(Loan.Type.HOME,amount,120,date);
                assertEquals(id,quote.policyId());
                assertEquals(new BigDecimal("8.1250"),quote.annualRate());
                assertThrows(IllegalArgumentException.class,()->service.quote(Loan.Type.HOME,amount,241,date));
                assertThrows(IllegalArgumentException.class,()->service.quote(Loan.Type.HOME,BigDecimal.ONE,120,date));
                assertThrows(IllegalStateException.class,()->service.quote(Loan.Type.PERSONAL,amount,120,date));
                assertThrows(IllegalStateException.class,()->service.quote(Loan.Type.HOME,amount,120,date.plusDays(1)));
                assertThrows(DataAccessException.class,()->jdbc.update("UPDATE loan_product_policies SET annual_rate=1 WHERE id=?",id));
                assertThrows(DataAccessException.class,()->jdbc.update("DELETE FROM loan_product_policies WHERE id=?",id));
            } finally {c.rollback();}
        }
    }
}
