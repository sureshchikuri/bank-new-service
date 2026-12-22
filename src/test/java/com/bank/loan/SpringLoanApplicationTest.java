package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
@SpringBootTest(classes=SpringLoanApplicationTest.Config.class,webEnvironment=SpringBootTest.WebEnvironment.NONE)
class SpringLoanApplicationTest {
    @Configuration @EnableAutoConfiguration
    @EntityScan(basePackages={"com.bank.loan","com.bank.account","com.bank.customer","com.bank.ledger"})
    @EnableJpaRepositories(basePackages={"com.bank.loan","com.bank.account","com.bank.customer","com.bank.ledger"})
    @Import({ApprovedLoanPolicyService.class,LoanApplicationService.class,IdempotentLoanApplicationService.class,LoanDecisionService.class,LoanDisbursementService.class,LoanRepaymentService.class,LoanQueryService.class,com.bank.ledger.LedgerService.class})
    static class Config {}
    @DynamicPropertySource static void database(DynamicPropertyRegistry r){
        r.add("spring.datasource.url",()->System.getenv("BANK_TEST_DB_URL"));
        r.add("spring.datasource.username",()->System.getenv("BANK_TEST_DB_USER"));
        r.add("spring.datasource.password",()->System.getenv("BANK_TEST_DB_PASSWORD"));
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired IdempotentLoanApplicationService applications;
    @Autowired PlatformTransactionManager manager;
    @Autowired LoanDecisionService decisions;
    @Autowired LoanDisbursementService disbursements;
    @Autowired LoanRepaymentService repayments;
    @Autowired LoanQueryService queries;
    @Test void concurrentReplayAndRollback() throws Exception {
        long user=user("CUSTOMER"),other=user("CUSTOMER");
        var pool=Executors.newFixedThreadPool(2);
        try {
            long account=account(user),foreign=account(other);
            var date=LocalDate.of(2197,1,1);
            long admin=user("ADMIN");
            String version=UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO loan_product_policies(policy_version,loan_type,minimum_principal,maximum_principal,
                minimum_months,maximum_months,annual_rate,effective_from,effective_until_exclusive)
                VALUES (?,'HOME',10000,1000000,12,240,8.1250,?,?)
                """,version,date,date.plusDays(1));
            jdbc.update("UPDATE loan_product_policies SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE policy_version=?",admin,version);
            var amount=new BigDecimal("100000.00");
            assertEquals(404,assertThrows(ResponseStatusException.class,()->applications.apply(user,foreign,Loan.Type.HOME,amount,120,"foreign",date)).getStatusCode().value());
            var tx=new TransactionTemplate(manager);
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                applications.apply(user,account,Loan.Type.HOME,amount,120,"retry",date);
                throw new IllegalStateException("Simulated rollback");
            }));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE account_id=?",Long.class,account));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM loan_application_requests WHERE user_id=?",Long.class,user));
            var gate=new CyclicBarrier(2);
            Callable<Long> task=()->{
                gate.await(10,TimeUnit.SECONDS);
                return applications.apply(user,account,Loan.Type.HOME,amount,120,"retry",date);
            };
            var first=pool.submit(task);var second=pool.submit(task);
            long id=first.get(30,TimeUnit.SECONDS);
            assertEquals(id,second.get(30,TimeUnit.SECONDS).longValue());
            assertEquals(id,applications.apply(user,account,Loan.Type.HOME,amount,120,"retry",date.plusDays(1)));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->applications.apply(user,account,Loan.Type.HOME,amount,121,"retry",date)).getStatusCode().value());
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM loans WHERE account_id=?",Long.class,account));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM loan_application_requests WHERE user_id=?",Long.class,user));
            assertEquals("APPLIED",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,id));
            assertEquals(403,assertThrows(ResponseStatusException.class,()->decisions.decide(user,id,true,date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->decisions.decide(admin,id,true,date.plusDays(1))).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                decisions.decide(admin,id,true,date);
                throw new IllegalStateException("Simulated decision rollback");
            }));
            assertEquals("APPLIED",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,id));
            var approved=decisions.decide(admin,id,true,date);
            assertEquals("APPROVED",approved.status());
            assertEquals(new BigDecimal("8.1250"),approved.annualRate());
            assertNotNull(approved.policyId());
            assertEquals(admin,jdbc.queryForObject("SELECT decided_by FROM loans WHERE id=?",Long.class,id).longValue());
            assertEquals(approved,decisions.decide(admin,id,true,date.plusDays(1)));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor_user_id=? AND action_code='LOAN_APPROVED' AND resource_id=?",Long.class,admin,id));
            assertEquals(409,assertThrows(ResponseStatusException.class,()->decisions.decide(admin,id,false,date)).getStatusCode().value());
            long rejected=applications.apply(user,account,Loan.Type.HOME,amount,120,"reject",date);
            assertEquals("REJECTED",decisions.decide(admin,rejected,false,date).status());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->decisions.decide(admin,rejected,true,date)).getStatusCode().value());
            long competing=applications.apply(user,account,Loan.Type.HOME,amount,120,"competing",date);
            long secondAdmin=user("ADMIN");
            try {
                var decisionGate=new CyclicBarrier(2);
                var approveTask=pool.submit(()->compete(decisionGate,admin,competing,true,date));
                var rejectTask=pool.submit(()->compete(decisionGate,secondAdmin,competing,false,date));
                int a=approveTask.get(30,TimeUnit.SECONDS),b=rejectTask.get(30,TimeUnit.SECONDS);
                assertTrue((a==200 && b==409)||(a==409 && b==200));
                assertEquals(a==200?"APPROVED":"REJECTED",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,competing));
                assertEquals(1L,jdbc.queryForObject("SELECT version FROM loans WHERE id=?",Long.class,competing));
            } finally {
                // Decision actor is retained until the loan fixture is removed.
            }
            assertEquals(new BigDecimal("2000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(403,assertThrows(ResponseStatusException.class,()->disbursements.disburse(user,id,date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->disbursements.disburse(admin,rejected,date)).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                disbursements.disburse(admin,id,date);
                throw new IllegalStateException("Simulated disbursement rollback");
            }));
            assertEquals("APPROVED",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,id));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM loan_installments WHERE loan_id=?",Long.class,id));
            assertEquals(new BigDecimal("2000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            var disbursementGate=new CyclicBarrier(2);
            var payout1=pool.submit(()->{
                disbursementGate.await(10,TimeUnit.SECONDS);
                return disbursements.disburse(admin,id,date);
            });
            var payout2=pool.submit(()->{
                disbursementGate.await(10,TimeUnit.SECONDS);
                return disbursements.disburse(secondAdmin,id,date);
            });
            var paid=payout1.get(30,TimeUnit.SECONDS);
            assertEquals(paid,payout2.get(30,TimeUnit.SECONDS));
            assertEquals(paid,disbursements.disburse(admin,id,date.plusDays(1)));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM audit_events e JOIN loans l ON l.id=e.resource_id AND l.disbursed_by=e.actor_user_id WHERE e.action_code='LOAN_DISBURSED' AND e.resource_type='LOAN' AND l.id=?",Long.class,id));
            assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,id));
            assertEquals(new BigDecimal("102000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(120L,jdbc.queryForObject("SELECT COUNT(*) FROM loan_installments WHERE loan_id=?",Long.class,id));
            assertEquals(amount,jdbc.queryForObject("SELECT SUM(principal) FROM loan_installments WHERE loan_id=?",BigDecimal.class,id));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,paid.transactionId()));
            assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            assertEquals(404,assertThrows(ResponseStatusException.class,()->repayments.repay(other,id,1,date)).getStatusCode().value());
            assertEquals(409,assertThrows(ResponseStatusException.class,()->repayments.repay(user,id,2,date)).getStatusCode().value());
            assertThrows(IllegalStateException.class,()->tx.executeWithoutResult(s->{
                repayments.repay(user,id,1,date);
                throw new IllegalStateException("Simulated repayment rollback");
            }));
            assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM loan_installments WHERE loan_id=? AND installment_number=1",String.class,id));
            assertEquals(new BigDecimal("102000.00"),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            var paymentGate=new CyclicBarrier(2);
            Callable<LoanRepaymentService.Receipt> payment=()->{
                paymentGate.await(10,TimeUnit.SECONDS);
                return repayments.repay(user,id,1,date);
            };
            var payment1=pool.submit(payment);var payment2=pool.submit(payment);
            var repayment=payment1.get(30,TimeUnit.SECONDS);
            assertEquals(repayment,payment2.get(30,TimeUnit.SECONDS));
            assertEquals(repayment,repayments.repay(user,id,1,date.plusDays(1)));
            assertEquals(new BigDecimal("102000.00").subtract(repayment.amount()),jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals("PAID",jdbc.queryForObject("SELECT status FROM loan_installments WHERE loan_id=? AND installment_number=1",String.class,id));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM ledger_entries WHERE transaction_id=?",Long.class,repayment.transactionId()));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            // Test-only balance fixture: exercise insufficient funds, then fund all remaining EMIs.
            BigDecimal before=jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account);
            jdbc.update("UPDATE bank_accounts SET balance=0 WHERE id=?",account);
            assertEquals(409,assertThrows(ResponseStatusException.class,()->repayments.repay(user,id,2,date)).getStatusCode().value());
            assertEquals("PENDING",jdbc.queryForObject("SELECT status FROM loan_installments WHERE loan_id=? AND installment_number=2",String.class,id));
            assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM transaction_requests WHERE user_id=?",Long.class,user));
            jdbc.update("UPDATE bank_accounts SET balance=? WHERE id=?",before,account);
            // Use a separate short loan for final closure, with a test-only approved policy.
            String shortVersion=UUID.randomUUID().toString();
            jdbc.update("""
                INSERT INTO loan_product_policies(policy_version,loan_type,minimum_principal,maximum_principal,
                minimum_months,maximum_months,annual_rate,effective_from,effective_until_exclusive)
                VALUES (?,'PERSONAL',1000,10000,1,2,0,?,?)
                """,shortVersion,date,date.plusDays(1));
            jdbc.update("UPDATE loan_product_policies SET approval_status='APPROVED',approved_by=?,approved_at=CURRENT_TIMESTAMP WHERE policy_version=?",admin,shortVersion);
            long shortLoan=applications.apply(user,account,Loan.Type.PERSONAL,new BigDecimal("1000.00"),2,"short",date);
            decisions.decide(admin,shortLoan,true,date);
            disbursements.disburse(admin,shortLoan,date);
            repayments.repay(user,shortLoan,1,date.plusMonths(1));
            assertEquals("ACTIVE",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,shortLoan));
            var last=repayments.repay(user,shortLoan,2,date.plusMonths(2));
            assertEquals("CLOSED",jdbc.queryForObject("SELECT status FROM loans WHERE id=?",String.class,shortLoan));
            assertEquals(last,repayments.repay(user,shortLoan,2,date.plusMonths(3)));
            assertEquals(before,jdbc.queryForObject("SELECT balance FROM bank_accounts WHERE id=?",BigDecimal.class,account));
            assertEquals(0,queries.details(user,shortLoan).outstandingPrincipal().signum());
            assertEquals("CLOSED",queries.details(user,shortLoan).status());
            assertEquals(2,queries.installments(user,shortLoan).size());
            assertEquals(404,assertThrows(ResponseStatusException.class,()->queries.installments(other,shortLoan)).getStatusCode().value());
            var overdue=new LoanOverdueScheduler(jdbc);
            overdue.markOverdue(date.plusMonths(2));
            assertEquals("PENDING",queries.installments(user,id).get(1).status());
            overdue.markOverdue(date.plusMonths(2).plusDays(1));
            assertEquals("OVERDUE",queries.installments(user,id).get(1).status());
            assertEquals("PAID",queries.installments(user,id).getFirst().status());
            assertEquals(0,overdue.markOverdue(date.plusMonths(2).plusDays(1)));
            var overduePayment=repayments.repay(user,id,2,date.plusMonths(2).plusDays(1));
            assertEquals("PAID",queries.installments(user,id).get(1).status());
            assertEquals(overduePayment.transactionId(),queries.installments(user,id).get(1).transactionId().longValue());
            assertEquals(0,jdbc.queryForObject("SELECT SUM(principal) FROM loan_installments WHERE loan_id=? AND status<>'PAID'",BigDecimal.class,id).compareTo(queries.details(user,id).outstandingPrincipal()));
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(30,TimeUnit.SECONDS))throw new IllegalStateException("Application workers did not terminate");
            for(long id:new long[]{user,other}){
                jdbc.update("DELETE FROM loan_application_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM loan_installments WHERE loan_id IN (SELECT l.id FROM loans l JOIN bank_accounts a ON a.id=l.account_id JOIN customers c ON c.id=a.customer_id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM loans WHERE account_id IN (SELECT a.id FROM bank_accounts a JOIN customers c ON a.customer_id=c.id WHERE c.user_id=?)",id);
                jdbc.update("DELETE FROM ledger_entries WHERE transaction_id IN (SELECT id FROM transaction_requests WHERE user_id=?)",id);
                jdbc.update("DELETE FROM transaction_requests WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_accounts WHERE customer_id IN (SELECT id FROM customers WHERE user_id=?)",id);
                jdbc.update("DELETE FROM customers WHERE user_id=?",id);
                jdbc.update("DELETE FROM bank_users WHERE id=?",id);
            }
            // Immutable approved policy and its approver remain in the disposable CI database.
        }
    }
    private int compete(CyclicBarrier gate,long admin,long loan,boolean approve,LocalDate date) throws Exception {
        gate.await(10,TimeUnit.SECONDS);
        try {decisions.decide(admin,loan,approve,date);return 200;}
        catch(ResponseStatusException e){return e.getStatusCode().value();}
    }
    private long user(String role){
        String email=UUID.randomUUID()+"@example.invalid";
        jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,?)",email,"test",role);
        return jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
    }
    private long account(long user){
        jdbc.update("INSERT INTO customers(user_id,full_name,date_of_birth,phone,address,pan_ciphertext,aadhaar_ciphertext) VALUES (?,'Test','1990-01-01','000','Test','test','test')",user);
        long customer=jdbc.queryForObject("SELECT id FROM customers WHERE user_id=?",Long.class,user);
        String number=UUID.randomUUID().toString().replace("-","").substring(0,12);
        jdbc.update("INSERT INTO bank_accounts(customer_id,account_number,account_type,status,balance) VALUES (?,?,'SAVINGS','ACTIVE',2000.00)",customer,number);
        return jdbc.queryForObject("SELECT id FROM bank_accounts WHERE account_number=?",Long.class,number);
    }
}
