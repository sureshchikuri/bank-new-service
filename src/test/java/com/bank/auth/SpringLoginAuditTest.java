package com.bank.auth;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringLoginAuditTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringLoginAuditTest {
    @Configuration @EnableAutoConfiguration @EntityScan(basePackages="com.bank.auth")
    @EnableJpaRepositories(basePackages="com.bank.auth") @Import(LoginService.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired LoginService login;
    @Autowired JdbcTemplate jdbc;
    @Test void failuresCommitAndExpiredLockRecovers(){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role,enabled) VALUES (?,?,'CUSTOMER',true)",email,new BCryptPasswordEncoder(12).encode("test-password"));
        long id=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        try{
            for(int i=0;i<5;i++)assertThrows(BadCredentialsException.class,()->login.authenticate(email,"wrong"));
            assertEquals(5,jdbc.queryForObject("SELECT failed_logins FROM bank_users WHERE id=?",Integer.class,id));
            assertThrows(BadCredentialsException.class,()->login.authenticate(email,"test-password"));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE resource_type='USER' AND resource_id=? AND action_code='LOGIN_LOCKED'",Long.class,id));
            jdbc.update("UPDATE bank_users SET locked_until=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 MINUTE) WHERE id=?",id);
            assertEquals(id,login.authenticate(email,"test-password").userId());
            assertEquals(0,jdbc.queryForObject("SELECT failed_logins FROM bank_users WHERE id=?",Integer.class,id));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE resource_type='USER' AND resource_id=? AND action_code='LOGIN_SUCCEEDED'",Long.class,id));
        }finally{jdbc.update("DELETE FROM bank_users WHERE id=?",id);}
    }
}
