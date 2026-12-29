package com.bank.ledger;

import com.bank.account.BankAccount;
import com.bank.customer.Customer;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringLedgerIntegrationTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringLedgerIntegrationTest {
    @Configuration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses={BankAccount.class,Customer.class,LedgerEntry.class})
    @EnableJpaRepositories(basePackages={"com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import({LedgerService.class,TransferRecoveryService.class,com.bank.report.LedgerMonitoringService.class,com.bank.audit.AuditQueryService.class,com.bank.report.ReconciliationService.class,com.bank.report.ReconciliationReviewService.class,com.bank.report.OperationalAlertQueue.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired LedgerService service;
    @Autowired TransferRecoveryService recovery;
    @Autowired JdbcTemplate jdbc;
    @Autowired com.bank.report.LedgerMonitoringService monitoring;
    @Autowired com.bank.audit.AuditQueryService audits;
    @Autowired com.bank.report.ReconciliationService reconciliation;
    @Autowired com.bank.report.ReconciliationReviewService reviews;
    @Autowired com.bank.report.OperationalAlertQueue alerts;
    @Test void frozenDestinationRollsBackSourceDebit(){
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            long source=account(customer,"ACTIVE","100.00");
            long target=account(customer,"FROZEN","0.00");
            var error=assertThrows(ResponseStatusException.class,()->service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("25.00"),"rollback"));
            assertEquals(409,error.getStatusCode().value());
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,source));
            assertEquals(new BigDecimal("0.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
        } finally {
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }
    private long account(long customer,String status,String amount){
        String number=String.format(java.util.Locale.ROOT,"%012d",java.util.concurrent.ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS',?,?)",customer,number,status,new BigDecimal(amount));
        return jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
    }

    @Test void concurrentTransfersCannotOverdrawAndReplayIsSafe() throws Exception {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            long source=account(customer,"ACTIVE","100.00");
            long target=account(customer,"ACTIVE","0.00");
            var start=new java.util.concurrent.CountDownLatch(1);
            java.util.function.Function<String,java.util.concurrent.Callable<Long>> transfer=key->()->{
                if(!start.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("start timeout");
                try{return service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("80.00"),key).transactionId();}
                catch(ResponseStatusException ex){assertEquals(409,ex.getStatusCode().value());return null;}
            };
            var first=pool.submit(transfer.apply("first"));
            var second=pool.submit(transfer.apply("second"));
            start.countDown();
            Long a=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
            Long b=second.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertTrue((a==null) != (b==null));
            Long winner=a!=null?a:b;
            assertEquals(winner,service.execute(user,LedgerService.Operation.TRANSFER,source,target,new BigDecimal("80.00"),a!=null?"first":"second").transactionId());
            assertEquals(new BigDecimal("20.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,source));
            assertEquals(new BigDecimal("80.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,winner));
            assertEquals(0,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE transaction_id=?",BigDecimal.class,winner).signum());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }

    @Test void concurrentRecoveryPreparationSettlementAndCancellationRemainAtomic() throws Exception {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash) VALUES (?,?)",email,"test");
        long user=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
            long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
            long source=account(customer,"ACTIVE","100.00");
            long target=account(customer,"ACTIVE","0.00");
            String number=jdbc.queryForObject("SELECT account_number FROM bank_accounts WHERE id=?",String.class,target);
            var payment=new NumberTransferController.Request(source,number,new BigDecimal("25.00"));
            var prepareStart=new java.util.concurrent.CountDownLatch(1);
            var a=pool.submit(()->{
                assertTrue(prepareStart.await(10,java.util.concurrent.TimeUnit.SECONDS));
                return recovery.prepare(user,"prepare-a",payment);
            });
            var b=pool.submit(()->{
                assertTrue(prepareStart.await(10,java.util.concurrent.TimeUnit.SECONDS));
                return recovery.prepare(user,"prepare-b",payment);
            });
            prepareStart.countDown();
            String key=a.get(30,java.util.concurrent.TimeUnit.SECONDS).key();
            assertEquals(key,b.get(30,java.util.concurrent.TimeUnit.SECONDS).key());
            assertEquals(1,recovery.list(user).size());

            var race=new java.util.concurrent.CountDownLatch(1);
            var send=pool.submit(()->{
                assertTrue(race.await(10,java.util.concurrent.TimeUnit.SECONDS));
                try{return service.execute(user,LedgerService.Operation.TRANSFER,source,target,payment.amount(),key).transactionId();}
                catch(ResponseStatusException ex){assertEquals(409,ex.getStatusCode().value());return null;}
            });
            var cancel=pool.submit(()->{
                assertTrue(race.await(10,java.util.concurrent.TimeUnit.SECONDS));
                try{recovery.close(user,key,true);return true;}
                catch(ResponseStatusException ex){assertEquals(409,ex.getStatusCode().value());return false;}
            });
            race.countDown();
            Long committed=send.get(30,java.util.concurrent.TimeUnit.SECONDS);
            boolean cancelled=cancel.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(cancelled,committed==null);
            if(cancelled){
                var blocked=assertThrows(ResponseStatusException.class,()->service.execute(user,LedgerService.Operation.TRANSFER,source,target,payment.amount(),key));
                assertEquals(409,blocked.getStatusCode().value());
            } else {
                assertEquals(committed,service.transferReceipt(user,source,number,payment.amount(),key).transactionId());
                recovery.close(user,key,false);
            }
            // Two simultaneous submissions of another reserved payment produce one receipt and two postings.
            var duplicate=new NumberTransferController.Request(source,number,new BigDecimal("10.00"));
            String second=recovery.prepare(user,"duplicate",duplicate).key();
            var duplicateStart=new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.Callable<Long> submit=()->{
                assertTrue(duplicateStart.await(10,java.util.concurrent.TimeUnit.SECONDS));
                return service.execute(user,LedgerService.Operation.TRANSFER,source,target,duplicate.amount(),second).transactionId();
            };
            var first=pool.submit(submit);
            var secondSend=pool.submit(submit);
            duplicateStart.countDown();
            long id=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(id,secondSend.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(id,service.transferReceipt(user,source,number,duplicate.amount(),second).transactionId());
            recovery.close(user,second,false);
            BigDecimal total=cancelled?new BigDecimal("10.00"):new BigDecimal("35.00");
            assertEquals(new BigDecimal("100.00").subtract(total),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,source));
            assertEquals(total,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,target));
            assertEquals(total.negate(),jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE account_id=?",BigDecimal.class,source));
            assertEquals(total,jdbc.queryForObject("SELECT SUM(amount) FROM ledger_entries WHERE account_id=?",BigDecimal.class,target));
            assertEquals(cancelled?1L:2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,id));
            assertTrue(recovery.list(user).isEmpty());
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS);
            jdbc.update("DELETE FROM transfer_recovery WHERE user_id=?",user);
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",user);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",user);
            jdbc.update("DELETE FROM customers WHERE user_id=?",user);
            jdbc.update("DELETE FROM bank_users WHERE id=?",user);
        }
    }

    private long syntheticUser(String role) {
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role,enabled) VALUES (?,?,?,true)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    private long syntheticAccount(long user) {
        jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
        return account(jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user),"ACTIVE","0.00");
    }
    private record TimedReceipt(String key,long receipt,long elapsedNanos) {}

    @Test void concurrentBidirectionalLoadPreservesLedgerAndAuditPagination() throws Exception {
        long first=syntheticUser("CUSTOMER"), second=syntheticUser("CUSTOMER"), admin=syntheticUser("ADMIN");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            long a=syntheticAccount(first), b=syntheticAccount(second);
            service.cash(admin,LedgerService.Operation.DEPOSIT,a,new BigDecimal("100.00"),"fund-a");
            service.cash(admin,LedgerService.Operation.DEPOSIT,b,new BigDecimal("100.00"),"fund-b");
            long initialLedger=jdbc.queryForObject("SELECT MAX(id) FROM transaction_requests",Long.class);
            long initialAudit=jdbc.queryForObject("SELECT MAX(id) FROM audit_events",Long.class);
            var start=new java.util.concurrent.CountDownLatch(1);
            var futures=new java.util.ArrayList<java.util.concurrent.Future<TimedReceipt>>();
            for(int i=0;i<32;i++){
                final int number=i;
                for(int replay=0;replay<2;replay++)futures.add(pool.submit(()->{
                    assertTrue(start.await(10,java.util.concurrent.TimeUnit.SECONDS));
                    long before=System.nanoTime();
                    boolean forward=number%2==0;
                    String key="load-"+number;
                    long id=service.execute(forward?first:second,LedgerService.Operation.TRANSFER,
                        forward?a:b,forward?b:a,new BigDecimal("1.25"),key).transactionId();
                    return new TimedReceipt(key,id,System.nanoTime()-before);
                }));
            }
            long started=System.nanoTime();
            start.countDown();
            var receipts=new java.util.HashMap<String,Long>();
            var timings=new java.util.ArrayList<Long>();
            long deadline=started+java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
            for(var future:futures){
                var result=future.get(Math.max(1,deadline-System.nanoTime()),java.util.concurrent.TimeUnit.NANOSECONDS);
                Long prior=receipts.putIfAbsent(result.key(),result.receipt());
                if(prior!=null)assertEquals(prior.longValue(),result.receipt());
                timings.add(result.elapsedNanos());
            }
            long elapsed=System.nanoTime()-started;
            assertEquals(32,receipts.size());
            assertEquals(32,new java.util.HashSet<>(receipts.values()).size());
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
            assertEquals(new BigDecimal("100.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,b));
            assertEquals(32L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id IN (?,?)",Long.class,first,second));
            assertEquals(64L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id IN (?,?))",Long.class,first,second));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT transaction_id FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id IN (?,?)) GROUP BY transaction_id HAVING COUNT(*)<>2 OR SUM(amount)<>0) x",Long.class,first,second));
            var checks=monitoring.accounts(admin,a-1,2);
            assertEquals(java.util.List.of(a,b),checks.stream().map(com.bank.report.LedgerMonitoringService.AccountCheck::id).toList());
            assertTrue(checks.stream().allMatch(c->c.status().equals("MATCHED") && c.difference().equals("0.00")));
            long cursor=initialLedger;
            var seen=new java.util.HashSet<Long>();
            for(int page=0;page<5;page++){
                var batch=monitoring.transactions(admin,cursor,10);
                if(batch.isEmpty())break;
                for(var check:batch){
                    assertTrue(check.id()>cursor);
                    cursor=check.id();
                    assertEquals("MATCHED",check.status());
                    assertTrue(seen.add(check.id()));
                }
                if(batch.size()<10)break;
            }
            assertEquals(new java.util.HashSet<>(receipts.values()),seen);
            var history=audits.history(admin,first,"LEDGER_POSTED",initialAudit,100);
            assertEquals(16,history.size());
            var firstPage=audits.history(admin,first,"LEDGER_POSTED",initialAudit,5);
            assertEquals(history.subList(0,5),firstPage);
            assertEquals(history.subList(5,16),audits.history(admin,first,"LEDGER_POSTED",firstPage.getLast().id(),100));
            assertEquals(32,audits.history(admin,null,"LEDGER_POSTED",initialAudit,100).size());
            assertEquals(16,audits.history(admin,first,null,initialAudit,100).size());
            assertTrue(audits.history(admin,first,"RECOVERY_PREPARED",initialAudit,100).isEmpty());
            // Exercise actual indexed predicates; record possible and selected index rather than forcing the optimizer.
            var plans=java.util.List.of(
                jdbc.queryForMap("EXPLAIN SELECT id FROM audit_events WHERE action_code=? AND id>? ORDER BY id LIMIT 50","LEDGER_POSTED",initialAudit),
                jdbc.queryForMap("EXPLAIN SELECT id FROM audit_events WHERE actor_user_id=? AND action_code=? AND id>? ORDER BY id LIMIT 50",first,"LEDGER_POSTED",initialAudit),
                jdbc.queryForMap("EXPLAIN SELECT id FROM fraud_alerts WHERE review_status=? AND id>? ORDER BY id LIMIT 50","OPEN",0),
                jdbc.queryForMap("EXPLAIN SELECT SUM(amount) FROM ledger_entries WHERE account_id=?",a));
            for(int i=0;i<plans.size();i++){
                var plan=plans.get(i);
                System.out.printf("MONITOR_PLAN query=%d possible=%s selected=%s estimatedRows=%s%n",i+1,plan.get("possible_keys"),plan.get("key"),plan.get("rows"));
            }
            // Optimizer choices depend on table size/statistics. Verify indexes exist but do not
            // hard-code a small-fixture query plan as a production plan requirement.
            assertEquals(3L,jdbc.queryForObject("SELECT COUNT(DISTINCT index_name) FROM information_schema.statistics WHERE table_schema=DATABASE() AND ((table_name='audit_events' AND index_name IN ('idx_audit_action','idx_audit_actor_action')) OR (table_name='fraud_alerts' AND index_name='idx_fraud_review'))",Long.class));
            timings.sort(Long::compareTo);
            System.out.printf(java.util.Locale.ROOT,
                "LEDGER_LOAD workers=8 submissions=64 unique=32 elapsedMs=%.2f submissionsPerSecond=%.2f p50Ms=%.2f p95Ms=%.2f maxMs=%.2f%n",
                elapsed/1e6,64e9/elapsed,timings.get(31)/1e6,timings.get(60)/1e6,timings.getLast()/1e6);
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS));
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id IN (?,?,?))",first,second,admin);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id IN (?,?,?)",first,second,admin);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id IN (?,?))",first,second);
            jdbc.update("DELETE FROM customers WHERE user_id IN (?,?)",first,second);
            jdbc.update("DELETE FROM bank_users WHERE id IN (?,?,?)",first,second,admin);
        }
    }

    @Test void persistentReconciliationResumesAcrossBatchesAndRecordsDiscrepancies() throws Exception {
        long first=syntheticUser("CUSTOMER"), second=syntheticUser("CUSTOMER"), admin=syntheticUser("ADMIN");
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            long a=syntheticAccount(first),b=syntheticAccount(second);
            service.cash(admin,LedgerService.Operation.DEPOSIT,a,new BigDecimal("200.00"),"fund-reconciliation");
            for(int i=0;i<105;i++)service.execute(first,LedgerService.Operation.TRANSFER,a,b,new BigDecimal("1.00"),"reconcile-"+i);
            jdbc.update("UPDATE bank_accounts SET balance=balance+0.01 WHERE id=?",a);
            String incomplete="incomplete-"+UUID.randomUUID();
            jdbc.update("INSERT INTO transaction_requests(user_id,idempotency_key,request_hash) VALUES (?,?,?)",first,incomplete,"0".repeat(64));
            long bad=jdbc.queryForObject("SELECT id FROM transaction_requests WHERE user_id=? AND idempotency_key=?",Long.class,first,incomplete);
            assertEquals(403,assertThrows(ResponseStatusException.class,()->reconciliation.advance(first,0,true)).getStatusCode().value());
            // Scheduled start uses no fabricated administrator ID.
            reconciliation.advanceScheduled();
            var run=reconciliation.runs(admin,0,1).getFirst();
            long id=run.id(),ceiling=run.transactionCeiling();
            assertTrue(ceiling>=bad);
            assertEquals(409,assertThrows(ResponseStatusException.class,()->reconciliation.advance(admin,0,true)).getStatusCode().value());
            long expectedAccounts=jdbc.queryForObject("SELECT COUNT(*) FROM bank_accounts WHERE id<=?",Long.class,run.accountCeiling());
            long expectedTransactions=jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE id<=?",Long.class,ceiling);
            // A new committed transfer is outside the frozen transaction ID ceiling.
            long late=service.execute(first,LedgerService.Operation.TRANSFER,a,b,new BigDecimal("1.00"),"after-ceiling").transactionId();
            assertTrue(late>ceiling);
            var firstBatch=pool.submit(()->reconciliation.advance(admin,id,false));
            var secondBatch=pool.submit(()->reconciliation.advance(admin,id,false));
            firstBatch.get(30,java.util.concurrent.TimeUnit.SECONDS);
            secondBatch.get(30,java.util.concurrent.TimeUnit.SECONDS);
            for(int i=0;i<100;i++){
                run=reconciliation.runs(admin,0,1).getFirst();
                if(run.completedAt()!=null)break;
                reconciliation.advance(admin,id,false);
            }
            assertEquals("COMPLETE",run.phase());
            assertEquals(expectedAccounts,run.accountsChecked());
            assertEquals(expectedTransactions,run.transactionsChecked());
            assertTrue(run.discrepancies()>=2);
            var findings=new java.util.ArrayList<com.bank.report.ReconciliationService.Finding>();
            long cursor=0;
            for(int page=0;page<100;page++){
                var rows=reconciliation.findings(admin,id,cursor,10);
                findings.addAll(rows);
                if(rows.isEmpty())break;
                cursor=rows.getLast().id();
                if(rows.size()<10)break;
            }
            assertEquals(run.discrepancies(),findings.size());
            assertEquals(1,findings.stream().filter(f->f.kind().equals("ACCOUNT") && f.resourceId()==a && f.difference().equals("0.01")).count());
            assertEquals(1,findings.stream().filter(f->f.kind().equals("TRANSACTION") && f.resourceId()==bad && f.postingCount()==0).count());
            assertEquals(new BigDecimal("94.01"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
            assertEquals(new BigDecimal("106.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,b));
            // No new run for another scheduled tick or old advance after completion.
            reconciliation.advanceScheduled();
            assertEquals(id,reconciliation.runs(admin,0,1).getFirst().id());
            assertEquals(run,reconciliation.advance(admin,id,false));
            verifyInvestigationAndAlert(first,admin,id,findings.stream().filter(f->f.kind().equals("ACCOUNT")&&f.resourceId()==a).findFirst().orElseThrow().id());
            assertEquals(new BigDecimal("94.01"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,a));
            System.out.printf("RECONCILIATION_VERIFIED accounts=%d transactions=%d findings=%d%n",run.accountsChecked(),run.transactionsChecked(),run.discrepancies());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS));
            jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id IN (?,?,?))",first,second,admin);
            jdbc.update("DELETE FROM transaction_requests WHERE user_id IN (?,?,?)",first,second,admin);
            jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id IN (?,?))",first,second);
            jdbc.update("DELETE FROM customers WHERE user_id IN (?,?)",first,second);
            jdbc.update("DELETE FROM bank_users WHERE id IN (?,?,?)",first,second,admin);
        }
    }

    private void verifyInvestigationAndAlert(long customer,long admin,long run,long finding) throws Exception {
        var open=com.bank.report.ReconciliationReviewService.Status.OPEN;
        var investigating=com.bank.report.ReconciliationReviewService.Status.INVESTIGATING;
        var resolved=com.bank.report.ReconciliationReviewService.Status.RESOLVED;
        var reason=com.bank.report.ReconciliationReviewService.Reason.RECHECK_MATCHED;
        assertEquals(403,assertThrows(ResponseStatusException.class,()->reviews.review(customer,finding,open,investigating,null)).getStatusCode().value());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->reviews.review(admin,finding,open,resolved,reason)).getStatusCode().value());
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->reviews.review(admin,finding,open,investigating,null));
            var b=pool.submit(()->reviews.review(admin,finding,open,investigating,null));
            assertEquals(a.get(30,java.util.concurrent.TimeUnit.SECONDS),b.get(30,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(400,assertThrows(ResponseStatusException.class,()->reviews.review(admin,finding,investigating,resolved,null)).getStatusCode().value());
            assertEquals(resolved,reviews.review(admin,finding,investigating,resolved,reason).status());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->reviews.review(admin,finding,open,investigating,null)).getStatusCode().value());
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE resource_type='RECONCILIATION_FINDING' AND resource_id=?",Long.class,finding));
            var updated=reconciliation.findings(admin,run,finding-1,1).getFirst();
            assertEquals("RESOLVED",updated.reviewStatus());assertEquals("RECHECK_MATCHED",updated.reviewReason());
            assertEquals("0.01",updated.difference());
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM reconciliation_alerts WHERE run_id=?",Long.class,run));
            assertEquals(403,assertThrows(ResponseStatusException.class,()->alerts.list(customer,0,100)).getStatusCode().value());
            long alert=jdbc.queryForObject("SELECT id FROM reconciliation_alerts WHERE run_id=?",Long.class,run);
            var first=pool.submit(()->alerts.claim());
            var second=pool.submit(()->alerts.claim());
            var claimA=first.get(30,java.util.concurrent.TimeUnit.SECONDS);
            var claimB=second.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(claimA.isPresent()!=claimB.isPresent());
            var old=claimA.orElseGet(claimB::get);
            assertEquals(alert,old.id());
            assertTrue(alerts.failed(old));assertTrue(alerts.claim().isEmpty());
            jdbc.update("UPDATE reconciliation_alerts SET available_at=DATE_SUB(CURRENT_TIMESTAMP(6),INTERVAL 1 SECOND) WHERE id=?",alert);
            var lease=alerts.claim().orElseThrow();
            jdbc.update("UPDATE reconciliation_alerts SET lease_until=DATE_SUB(CURRENT_TIMESTAMP(6),INTERVAL 1 SECOND) WHERE id=?",alert);
            var renewed=alerts.claim().orElseThrow();
            assertFalse(alerts.sent(lease));assertFalse(alerts.sent(old));assertTrue(alerts.failed(renewed));
            var mail=org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
            var worker=new com.bank.report.OperationalAlertWorker(alerts,mail,"bank@example.invalid","ops@example.invalid");
            org.mockito.Mockito.doThrow(new org.springframework.mail.MailSendException("synthetic failure")).doNothing().when(mail).send(org.mockito.ArgumentMatchers.any(org.springframework.mail.SimpleMailMessage.class));
            jdbc.update("UPDATE reconciliation_alerts SET available_at=DATE_SUB(CURRENT_TIMESTAMP(6),INTERVAL 1 SECOND) WHERE id=?",alert);
            worker.deliver();
            assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM reconciliation_alerts WHERE id=?",String.class,alert));
            jdbc.update("UPDATE reconciliation_alerts SET available_at=DATE_SUB(CURRENT_TIMESTAMP(6),INTERVAL 1 SECOND) WHERE id=?",alert);
            worker.deliver();
            var sent=alerts.list(admin,alert-1,1).getFirst();
            assertEquals("SENT",sent.status());assertEquals(5,sent.attempts());assertNotNull(sent.sentAt());
            var messages=org.mockito.ArgumentCaptor.forClass(org.springframework.mail.SimpleMailMessage.class);
            org.mockito.Mockito.verify(mail,org.mockito.Mockito.times(2)).send(messages.capture());
            assertArrayEquals(new String[]{"ops@example.invalid"},messages.getValue().getTo());
            assertFalse(messages.getValue().getText().contains("0.01"));
            assertThrows(IllegalArgumentException.class,()->new com.bank.report.OperationalAlertWorker(alerts,mail,"bank@example.invalid",""));
            // Separate disposable terminal-failure fixture, independent of the current run pointer.
            var keys=new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbc.update(connection->connection.prepareStatement("INSERT INTO reconciliation_runs(phase,completed_at,account_ceiling,transaction_ceiling,discrepancies) VALUES ('COMPLETE',CURRENT_TIMESTAMP(6),0,0,1)",java.sql.Statement.RETURN_GENERATED_KEYS),keys);
            long terminalRun=keys.getKey().longValue();
            try {
                jdbc.update("INSERT INTO reconciliation_alerts(run_id,attempts) VALUES (?,4)",terminalRun);
                var finalClaim=alerts.claim().orElseThrow();assertEquals(5,finalClaim.attempts());
                assertTrue(alerts.failed(finalClaim));
                assertEquals("FAILED",jdbc.queryForObject("SELECT status FROM reconciliation_alerts WHERE run_id=?",String.class,terminalRun));
                assertTrue(alerts.claim().isEmpty());
            } finally {
                jdbc.update("DELETE FROM reconciliation_alerts WHERE run_id=?",terminalRun);
                jdbc.update("DELETE FROM reconciliation_runs WHERE id=?",terminalRun);
            }
            System.out.println("RECONCILIATION_REVIEW_ALERT_VERIFIED concurrentReview=true duplicateAlert=0 staleLeaseRejected=true mockedEmail=true retryAttempts=5 terminalFailure=true");
        } finally {pool.shutdownNow();assertTrue(pool.awaitTermination(30,java.util.concurrent.TimeUnit.SECONDS));}
    }
}
