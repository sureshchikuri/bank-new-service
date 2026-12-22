package com.bank.report;
import java.util.UUID;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringFinancialReportTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringFinancialReportTest {
    @Configuration @EnableAutoConfiguration @Import(FinancialReportService.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired FinancialReportService reports;
    @Autowired JdbcTemplate jdbc;
    private long user(String role){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,?)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    @Test @Transactional void accountBalanceAndAllReportQueries(){
        long admin=user("ADMIN"),owner=user("CUSTOMER");
        jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Report Test','1990-01-01','000','Test','test','test')",owner);
        long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,owner);
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',1234.56)",customer,UUID.randomUUID().toString().replace("-","").substring(0,12));
        long account=jdbc.queryForObject("SELECT id FROM bank_accounts WHERE customer_id=?",Long.class,customer);
        var csv=reports.export(admin,FinancialReportService.Report.ACCOUNTS,account-1,1,null,null);
        assertTrue(csv.contains("\""+account+"\",\"SAVINGS\",\"ACTIVE\",\"1234.56\""));
        assertFalse(csv.contains("Report Test"));
        for(var report:FinancialReportService.Report.values()){
            var result=reports.export(admin,report,0,10,LocalDate.of(2026,1,1),LocalDate.of(2026,1,31));
            assertTrue(result.startsWith(report.header+"\r\n"));
        }
        assertEquals(403,assertThrows(ResponseStatusException.class,()->reports.export(owner,FinancialReportService.Report.ACCOUNTS,0,1,null,null)).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->reports.export(admin,FinancialReportService.Report.ACCOUNTS,0,1001,null,null)).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->reports.export(admin,FinancialReportService.Report.TRANSACTIONS,0,10,LocalDate.of(2026,1,1),LocalDate.of(2026,2,1))).getStatusCode().value());
    }
}
