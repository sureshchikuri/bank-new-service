package com.bank.deposit;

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
class MySqlApprovedPrematurePolicyTest {
    @Test void resolvesOriginalApprovedTermsAndRejectsMissingOrAmbiguousPolicy() throws Exception {
        String url=System.getenv("BANK_TEST_DB_URL"),user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)){
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                var policy=new ApprovedFixedDepositPrematurePolicy(jdbc);
                var opened=LocalDate.of(2197,1,1);
                String email=UUID.randomUUID()+"@example.invalid";
                jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
                long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
                long card=card(jdbc,opened),legacy=card(jdbc,opened),ambiguous=card(jdbc,opened);
                assertThrows(IllegalStateException.class,()->policy.terms(card,opened,opened.plusDays(10)));
                for(long id:new long[]{card,ambiguous}){
                    jdbc.update("UPDATE fixed_deposit_rate_cards SET premature_penalty_points=1.0000 WHERE id=?",id);
                    jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,5.0000)",id);
                }
                jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,10,40,6.0000)",ambiguous);
                for(long id:new long[]{card,legacy,ambiguous})
                    jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,id);
                var terms=policy.terms(card,opened,opened.plusDays(30));
                assertEquals(new BigDecimal("5.0000"),terms.applicableRate());
                assertEquals(new BigDecimal("1.0000"),terms.penaltyPoints());
                assertEquals(0,policy.terms(card,opened,opened.plusDays(6)).applicableRate().signum());
                assertThrows(IllegalStateException.class,()->policy.terms(legacy,opened,opened.plusDays(10)));
                assertThrows(IllegalStateException.class,()->policy.terms(ambiguous,opened,opened.plusDays(10)));
                assertThrows(IllegalStateException.class,()->policy.terms(card,opened,opened.plusDays(31)));
                assertThrows(IllegalStateException.class,()->policy.terms(card,opened.plusDays(2),opened.plusDays(10)));
                assertThrows(DataAccessException.class,()->jdbc.update("UPDATE fixed_deposit_rate_cards SET premature_penalty_points=0 WHERE id=?",card));
            } finally {c.rollback();}
        }
    }
    private long card(JdbcTemplate jdbc,LocalDate opened){
        String version=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,opened,opened.plusDays(1));
        return jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
    }
}
