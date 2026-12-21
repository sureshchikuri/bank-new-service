package com.bank.deposit;

import java.sql.*;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositApprovalTest {
    @Test void approvesOnceAndRejectsOverlappingSchedule() throws SQLException {
        String url=System.getenv("BANK_TEST_DB_URL"), user=System.getenv("BANK_TEST_DB_USER"),
            password=System.getenv("BANK_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url,user,password).load().migrate();
        try(var c=DriverManager.getConnection(url,user,password)) {
            c.setAutoCommit(false);
            try {
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(c,true));
                var service=new FixedDepositRateApprovalService(jdbc);
                long admin=insert(c,"INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",UUID.randomUUID()+"@example.invalid","test");
                var jwt=Jwt.withTokenValue("test").header("alg","none").subject(Long.toString(admin)).build();
                SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                var start=LocalDate.of(2091,1,1);
                long first=card(c,start,start.plusDays(10));
                long overlapping=card(c,start.plusDays(1),start.plusDays(11));
                long adjacent=card(c,start.plusDays(10),start.plusDays(20));
                service.approve(first);
                assertEquals("APPROVED",jdbc.queryForObject("SELECT approval_status FROM fixed_deposit_rate_cards WHERE id=?",String.class,first));
                assertEquals(admin,jdbc.queryForObject("SELECT approved_by FROM fixed_deposit_rate_cards WHERE id=?",Long.class,first).longValue());
                assertNotNull(jdbc.queryForObject("SELECT approved_at FROM fixed_deposit_rate_cards WHERE id=?",Timestamp.class,first));
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.approve(first)).getStatusCode().value());
                assertEquals(409,assertThrows(ResponseStatusException.class,()->service.approve(overlapping)).getStatusCode().value());
                assertEquals("DRAFT",jdbc.queryForObject("SELECT approval_status FROM fixed_deposit_rate_cards WHERE id=?",String.class,overlapping));
                service.approve(adjacent);
                assertEquals("APPROVED",jdbc.queryForObject("SELECT approval_status FROM fixed_deposit_rate_cards WHERE id=?",String.class,adjacent));
            } finally { SecurityContextHolder.clearContext(); c.rollback(); }
        }
    }
    private long card(Connection c,LocalDate start,LocalDate end)throws SQLException {
        long id=insert(c,"INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",UUID.randomUUID().toString(),start,end);
        insert(c,"INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,4.1250)",id);
        return id;
    }
    private long insert(Connection c,String sql,Object... args)throws SQLException {
        try(var p=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)) {
            for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
            assertEquals(1,p.executeUpdate());
            try(var rs=p.getGeneratedKeys()){assertTrue(rs.next());return rs.getLong(1);}
        }
    }
}
