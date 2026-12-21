package com.bank.deposit;

import java.sql.*;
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
class MySqlApprovedRateCardProtectionTest {
    @Test void approvedMetadataIsImmutable() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL"),user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)) {
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                String email=UUID.randomUUID()+"@example.invalid",version=UUID.randomUUID().toString();
                jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
                long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
                var start=LocalDate.of(2093,1,1);
                jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,start,start.plusDays(10));
                long id=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,version);
                assertEquals(1,jdbc.update("UPDATE fixed_deposit_rate_cards SET effective_until_exclusive=? WHERE id=?",start.plusDays(20),id));
                assertEquals(1,jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",admin,id));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_cards SET effective_until_exclusive=? WHERE id=?",start.plusDays(30),id));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_cards SET policy_version=? WHERE id=?",UUID.randomUUID().toString(),id));
                reject(()->jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='DRAFT',approved_by=NULL,approved_at=NULL WHERE id=?",id));
                assertEquals("APPROVED",jdbc.queryForObject("SELECT approval_status FROM fixed_deposit_rate_cards WHERE id=?",String.class,id));
                assertEquals(version,jdbc.queryForObject("SELECT policy_version FROM fixed_deposit_rate_cards WHERE id=?",String.class,id));
                assertEquals(start.plusDays(20),jdbc.queryForObject("SELECT effective_until_exclusive FROM fixed_deposit_rate_cards WHERE id=?",Date.class,id).toLocalDate());
            } finally { c.rollback(); }
        }
    }
    private void reject(Runnable update) {
        var e=assertThrows(DataAccessException.class,update::run);
        assertTrue(e.getMostSpecificCause().getMessage().contains("Approved rate card cannot be updated"));
    }
}
