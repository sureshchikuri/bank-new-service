package com.bank.deposit;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlApprovedRateDeletionProtectionTest {
    @Test void onlyDraftCardsAndBandsCanBeDeleted() throws Exception {
        String url=System.getenv("BANK_TEST_DB_URL"),user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)) {
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                String email=UUID.randomUUID()+"@example.invalid";
                jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
                long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
                long approved=card(jdbc),draft=card(jdbc);
                for(long id:new long[]{approved,draft}) {
                    jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,4.1250)",id);
                }
                jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,approved);
                reject(()->jdbc.update("DELETE FROM fixed_deposit_rate_bands WHERE rate_card_id=?",approved),"Approved rate band cannot be deleted");
                reject(()->jdbc.update("DELETE FROM fixed_deposit_rate_cards WHERE id=?",approved),"Approved rate card cannot be deleted");
                assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_rate_bands WHERE rate_card_id=?",Integer.class,approved).intValue());
                assertEquals("APPROVED",jdbc.queryForObject("SELECT approval_status FROM fixed_deposit_rate_cards WHERE id=?",String.class,approved));
                assertEquals(1,jdbc.update("DELETE FROM fixed_deposit_rate_bands WHERE rate_card_id=?",draft));
                assertEquals(1,jdbc.update("DELETE FROM fixed_deposit_rate_cards WHERE id=?",draft));
                assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_rate_cards WHERE id=?",Integer.class,draft).intValue());
            } finally { c.rollback(); }
        }
    }
    private long card(JdbcTemplate jdbc) {
        String v=UUID.randomUUID().toString();
        var start=LocalDate.of(2095,1,1);
        jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",v,start,start.plusDays(10));
        return jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,v);
    }
    private void reject(Runnable operation,String message) {
        var e=assertThrows(DataAccessException.class,operation::run);
        assertTrue(e.getMostSpecificCause().getMessage().contains(message));
    }
}
