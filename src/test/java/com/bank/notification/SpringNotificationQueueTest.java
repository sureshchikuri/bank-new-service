package com.bank.notification;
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
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringNotificationQueueTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringNotificationQueueTest {
    @Configuration @EnableAutoConfiguration @Import(NotificationQueue.class)
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired NotificationQueue queue;
    @Autowired JdbcTemplate jdbc;
    @Test void concurrentClaimsAndExpiredLeaseRecovery() throws Exception {
        // Isolate this queue test from other integration fixtures in the disposable database.
        jdbc.update("UPDATE notification_outbox SET available_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 1 DAY) WHERE status='PENDING'");
        String email=UUID.randomUUID()+"@example.test";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        jdbc.update("INSERT INTO notification_outbox(recipient_user_id,event_type,resource_id) VALUES (?,'TEST',1)",user);
        long id=jdbc.queryForObject("SELECT id FROM notification_outbox WHERE recipient_user_id=?",Long.class,user);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var gate=new CyclicBarrier(2);
            Callable<java.util.Optional<NotificationQueue.Claim>> claim=()->{gate.await(10,TimeUnit.SECONDS);return queue.claim();};
            var a=pool.submit(claim);var b=pool.submit(claim);
            var first=a.get(30,TimeUnit.SECONDS);var second=b.get(30,TimeUnit.SECONDS);
            assertNotEquals(first.isPresent(),second.isPresent());
            var old=first.orElseGet(second::orElseThrow);
            assertEquals(id,old.id());assertEquals(email,old.email());
            jdbc.update("UPDATE notification_outbox SET lease_until=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 SECOND) WHERE id=?",id);
            var recovered=queue.claim().orElseThrow();
            assertEquals(id,recovered.id());assertEquals(2,recovered.attempts());
            assertNotEquals(old.token(),recovered.token());
            assertFalse(queue.sent(old));assertFalse(queue.failed(old));
            assertTrue(queue.failed(recovered));assertTrue(queue.claim().isEmpty());
            for(int attempt=3;attempt<=5;attempt++){
                jdbc.update("UPDATE notification_outbox SET available_at=DATE_SUB(CURRENT_TIMESTAMP,INTERVAL 1 SECOND) WHERE id=?",id);
                var retry=queue.claim().orElseThrow();
                assertEquals(attempt,retry.attempts());assertTrue(queue.failed(retry));
            }
            assertEquals("FAILED",jdbc.queryForObject("SELECT status FROM notification_outbox WHERE id=?",String.class,id));
            assertTrue(queue.claim().isEmpty());
            jdbc.update("INSERT INTO notification_outbox(recipient_user_id,event_type,resource_id) VALUES (?,'TEST',2)",user);
            var success=queue.claim().orElseThrow();
            assertTrue(queue.sent(success));assertFalse(queue.sent(success));
            assertEquals("SENT",jdbc.queryForObject("SELECT status FROM notification_outbox WHERE id=?",String.class,success.id()));
        } finally {
            pool.shutdownNow();pool.awaitTermination(30,TimeUnit.SECONDS);
            jdbc.update("DELETE FROM notification_outbox WHERE recipient_user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }

    @Autowired org.springframework.transaction.PlatformTransactionManager manager;

    @Test void independentWorkersDrainSameRecipientWithoutDuplicateClaims() throws Exception {
        jdbc.update("UPDATE notification_outbox SET available_at=DATE_ADD(CURRENT_TIMESTAMP,INTERVAL 1 DAY) WHERE status='PENDING'");
        var email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'CUSTOMER')",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        try (var pool=Executors.newFixedThreadPool(2)) {
            for(int i=0;i<24;i++)
                jdbc.update("INSERT INTO notification_outbox(recipient_user_id,event_type,resource_id) VALUES (?,'TEST',?)",user,i);
            var ids=ConcurrentHashMap.<Long>newKeySet();
            var gate=new CyclicBarrier(2);
            Callable<Integer> work=()->{
                var worker=new NotificationQueue(jdbc);
                var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
                tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
                int delivered=0;
                for(int i=0;i<12;i++){
                    gate.await(10,TimeUnit.SECONDS);
                    var claim=tx.execute(status->worker.claim()).orElseThrow();
                    assertTrue(ids.add(claim.id()));
                    assertEquals(email,claim.email());
                    assertEquals(1,claim.attempts());
                    assertEquals(Boolean.TRUE,tx.execute(status->worker.sent(claim)));
                    delivered++;
                }
                return delivered;
            };
            var a=pool.submit(work);
            var b=pool.submit(work);
            assertEquals(12,a.get(45,TimeUnit.SECONDS));
            assertEquals(12,b.get(45,TimeUnit.SECONDS));
            assertEquals(24,ids.size());
            assertEquals(24,jdbc.queryForObject("SELECT COUNT(*) FROM notification_outbox WHERE recipient_user_id=? AND status='SENT' AND attempts=1",Integer.class,user));
            System.out.println("NOTIFICATION_WORKERS_VERIFIED workers=2 uniqueClaims=24 duplicateClaims=0");
        } finally {
            jdbc.update("DELETE FROM notification_outbox WHERE recipient_user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
}
