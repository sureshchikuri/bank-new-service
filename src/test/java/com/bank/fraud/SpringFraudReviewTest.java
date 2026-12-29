package com.bank.fraud;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringFraudReviewTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringFraudReviewTest {
    @Configuration @EnableAutoConfiguration @Import({FraudReviewService.class,FraudMonitoringService.class,FraudScanJob.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired FraudReviewService reviews;
    @Autowired FraudScanJob job;
    @Autowired JdbcTemplate jdbc;
    private long user(String role){
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role,enabled) VALUES (?,?,?,true)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    @Test void competingReviewsAndReplay() throws Exception {
        long a=user("ADMIN"),b=user("ADMIN"),customer=user("CUSTOMER");
        jdbc.update("INSERT INTO fraud_alerts(transaction_id,account_id,rule_code,observed_amount) VALUES (?,?,'HIGH_VALUE',100000)",customer,customer);
        long id=jdbc.queryForObject("SELECT id FROM fraud_alerts WHERE transaction_id=? AND account_id=? AND rule_code='HIGH_VALUE'",Long.class,customer,customer);
        var pool=Executors.newFixedThreadPool(2);
        try {
            assertEquals(403,assertThrows(ResponseStatusException.class,()->reviews.list(customer,0,50)).getStatusCode().value());
            assertEquals(id,reviews.list(a,id-1,1).getFirst().id());
            assertEquals(id,reviews.list(a,id-1,1,FraudReviewService.ReviewStatus.OPEN).getFirst().id());
            assertTrue(reviews.list(a,id-1,1,FraudReviewService.ReviewStatus.ESCALATED).stream().noneMatch(alert->alert.id()==id));
            var gate=new CyclicBarrier(2);
            var first=pool.submit(()->{gate.await(10,TimeUnit.SECONDS);return decide(a,id,FraudReviewService.Outcome.DISMISSED);});
            var second=pool.submit(()->{gate.await(10,TimeUnit.SECONDS);return decide(b,id,FraudReviewService.Outcome.ESCALATED);});
            int x=first.get(30,TimeUnit.SECONDS),y=second.get(30,TimeUnit.SECONDS);
            assertTrue((x==204 && y==409)||(x==409 && y==204));
            reviews.review(x==204?a:b,id,x==204?FraudReviewService.Outcome.DISMISSED:FraudReviewService.Outcome.ESCALATED);
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE resource_type='FRAUD_ALERT' AND resource_id=?",Long.class,id));
        } finally {
            pool.shutdownNow();pool.awaitTermination(30,TimeUnit.SECONDS);
            jdbc.update("DELETE FROM fraud_alerts WHERE id=?",id);
            jdbc.update("DELETE FROM bank_users WHERE id IN (?,?,?)",a,b,customer);
        }
    }
    private int decide(long actor,long id,FraudReviewService.Outcome outcome){
        try{reviews.review(actor,id,outcome);return 204;}
        catch(ResponseStatusException e){return e.getStatusCode().value();}
    }
    @Test void repeatedScanDoesNotDuplicateAlerts(){
        var rules=new FraudRules(new java.math.BigDecimal("1.00"),2);
        jdbc.update("UPDATE fraud_scan_state SET last_posting_id=0 WHERE id=1");
        job.runBatch(rules);
        long count=jdbc.queryForObject("SELECT COUNT(*) FROM fraud_alerts",Long.class);
        jdbc.update("UPDATE fraud_scan_state SET last_posting_id=0 WHERE id=1");
        job.runBatch(rules);
        assertEquals(count,jdbc.queryForObject("SELECT COUNT(*) FROM fraud_alerts",Long.class));
    }
}
