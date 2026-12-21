package com.bank.deposit;

import java.sql.DriverManager;
import java.time.LocalDate;
import java.util.UUID;
import java.math.BigDecimal;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.dao.DataAccessException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlApprovedRateBandProtectionTest {
    @Test void approvedBandsCannotBeUpdatedOrMoved() throws Exception {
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
                long approved=card(jdbc,LocalDate.of(2094,1,1));
                long draft=card(jdbc,LocalDate.of(2094,2,1));
                long a=band(jdbc,approved,7), b=band(jdbc,draft,31);
                assertEquals(1,jdbc.update("UPDATE fixed_deposit_rate_bands SET annual_rate=4.2500 WHERE id=?",a));
                jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,approved);
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_bands SET annual_rate=5.0000 WHERE id=?",a));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_bands SET minimum_days=8 WHERE id=?",a));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_bands SET maximum_days=90 WHERE id=?",a));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_bands SET rate_card_id=? WHERE id=?",draft,a));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_bands SET rate_card_id=? WHERE id=?",approved,b));
                assertEquals(0,new BigDecimal("4.2500").compareTo(jdbc.queryForObject("SELECT annual_rate FROM fixed_deposit_rate_bands WHERE id=?",BigDecimal.class,a)));
                assertEquals(approved,jdbc.queryForObject("SELECT rate_card_id FROM fixed_deposit_rate_bands WHERE id=?",Long.class,a).longValue());
                assertEquals(draft,jdbc.queryForObject("SELECT rate_card_id FROM fixed_deposit_rate_bands WHERE id=?",Long.class,b).longValue());
                assertEquals(1,jdbc.update("UPDATE fixed_deposit_rate_bands SET annual_rate=5.0000 WHERE id=?",b));
            } finally { c.rollback(); }
        }
    }
    private long card(JdbcTemplate jdbc,LocalDate start) {
        String v=UUID.randomUUID().toString();
        jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",v,start,start.plusDays(10));
        return jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,v);
    }
    private long band(JdbcTemplate jdbc,long card,int min) {
        jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,?,?,4.1250)",card,min,min+20);
        return jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_bands WHERE rate_card_id=? AND minimum_days=?",Long.class,card,min);
    }
    private void reject(Runnable update) {
        var e=assertThrows(DataAccessException.class,update::run);
        assertTrue(e.getMostSpecificCause().getMessage().contains("Approved rate band cannot be updated"));
    }
}
