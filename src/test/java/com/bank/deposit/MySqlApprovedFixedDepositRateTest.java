package com.bank.deposit;

import java.sql.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlApprovedFixedDepositRateTest {
    @Test void selectsOnlyApprovedEffectiveUnambiguousRates() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL"), user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)) {
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                var service=new ApprovedFixedDepositRateService(jdbc);
                var opening=LocalDate.of(2090,1,1);
                var maturity=opening.plusDays(30);
                var principal=new BigDecimal("1000");
                long approver=insert(c,"INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",UUID.randomUUID()+"@example.invalid","test");
                String version=UUID.randomUUID().toString();
                long card=insert(c,"INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",version,opening,opening.plusDays(1));
                String band="INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,?,?,?)";
                insert(c,band,card,7,30,new BigDecimal("4.1250"));
                assertThrows(IllegalStateException.class,()->service.quote(principal,opening,maturity));
                jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",approver,card);
                var quote=service.quote(principal,opening,maturity);
                assertEquals(card,quote.rateCardId());
                assertEquals(version,quote.policyVersion());
                assertEquals(new BigDecimal("4.1250"),quote.annualRate());
                assertThrows(IllegalStateException.class,()->service.quote(principal,opening.plusDays(1),maturity.plusDays(1)));
                assertThrows(IllegalStateException.class,()->service.quote(principal,opening,opening.plusDays(31)));
                var rejected=assertThrows(SQLException.class,()->insert(c,band,card,20,40,new BigDecimal("5.0000")));
                assertEquals("45000",rejected.getSQLState());
                assertEquals(quote,service.quote(principal,opening,maturity));
                long ambiguous=insert(c,"INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",UUID.randomUUID().toString(),opening.plusDays(5),opening.plusDays(6));
                insert(c,band,ambiguous,7,30,new BigDecimal("4.1250"));
                insert(c,band,ambiguous,20,40,new BigDecimal("5.0000"));
                jdbc.update("UPDATE fixed_deposit_rate_cards SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE id=?",approver,ambiguous);
                assertThrows(IllegalStateException.class,()->service.quote(principal,opening.plusDays(5),maturity.plusDays(5)));
                insert(c,"INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive,approval_status,approved_by,approved_at) VALUES (?,?,?,'APPROVED',?,CURRENT_TIMESTAMP)",UUID.randomUUID().toString(),opening,opening.plusDays(2),approver);
                assertThrows(IllegalStateException.class,()->service.quote(principal,opening,maturity));
            } finally { c.rollback(); }
        }
    }
    private long insert(Connection c,String sql,Object... args)throws SQLException {
        try(var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)) {
            for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
            assertEquals(1,p.executeUpdate());
            try(var rs=p.getGeneratedKeys()){assertTrue(rs.next());return rs.getLong(1);}
        }
    }
}
