package com.bank.deposit;

import java.sql.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL", matches="jdbc:mysql:.*")
class MySqlFixedDepositRateCardTest {
    @Test void enforcesRateCardConstraints() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL"), user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)) {
            c.setAutoCommit(false);
            try {
                String version=UUID.randomUUID().toString();
                String card="INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)";
                long id=insert(c,card,version,"2026-01-01","2027-01-01");
                assertThrows(SQLException.class,()->insert(c,card,version,"2026-01-01","2027-01-01"));
                assertThrows(SQLException.class,()->insert(c,card,UUID.randomUUID().toString(),"2027-01-01","2026-01-01"));
                String band="INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,?,?,?)";
                insert(c,band,id,7,30,new java.math.BigDecimal("3.1250"));
                assertThrows(SQLException.class,()->insert(c,band,id,7,40,4));
                assertThrows(SQLException.class,()->insert(c,band,id,6,30,4));
                assertThrows(SQLException.class,()->insert(c,band,id,31,30,4));
                assertThrows(SQLException.class,()->insert(c,band,id,31,60,-1));
                assertThrows(SQLException.class,()->insert(c,band,id,31,60,101));
                assertThrows(SQLException.class,()->insert(c,band,-1,31,60,4));
                try(var p=c.prepareStatement("SELECT annual_rate FROM fixed_deposit_rate_bands WHERE rate_card_id=?")) {
                    p.setLong(1,id);
                    try(var rs=p.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals(new java.math.BigDecimal("3.1250"),rs.getBigDecimal(1));
                        assertFalse(rs.next());
                    }
                }
            } finally { c.rollback(); }
        }
    }
    private long insert(Connection c,String sql,Object... args) throws SQLException {
        try(var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)) {
            for(int i=0;i<args.length;i++) p.setObject(i+1,args[i]);
            assertEquals(1,p.executeUpdate());
            try(var rs=p.getGeneratedKeys()) { assertTrue(rs.next()); return rs.getLong(1); }
        }
    }
}
