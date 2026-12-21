package com.bank.deposit;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BANK_TEST_DB_URL",matches="jdbc:mysql:.*")
class MySqlFixedDepositApprovalConcurrencyTest {
    @Test void onlyOneOverlappingApprovalCommits() throws Exception {
        var ds=new DriverManagerDataSource(System.getenv("BANK_TEST_DB_URL"),
            System.getenv("BANK_TEST_DB_USER"),System.getenv("BANK_TEST_DB_PASSWORD"));
        Flyway.configure().dataSource(ds).load().migrate();
        var jdbc=new JdbcTemplate(ds);
        var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        var service=new FixedDepositRateApprovalService(jdbc);
        String email=UUID.randomUUID()+"@example.invalid";
        String version=UUID.randomUUID().toString();
        // Unique future interval; committed approved fixtures are retained in the disposable test database.
        var start=LocalDate.of(3000,1,1).plusDays(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000)*20L);
        var pool=Executors.newFixedThreadPool(2);
        try {
            jdbc.update("INSERT INTO bank_users(email,password_hash,role) VALUES (?,?,'ADMIN')",email,"test");
            long admin=jdbc.queryForObject("SELECT id FROM bank_users WHERE email=?",Long.class,email);
            long[] ids=new long[2];
            for(int i=0;i<2;i++){
                String v=version+"-"+i;
                jdbc.update("INSERT INTO fixed_deposit_rate_cards(policy_version,effective_from,effective_until_exclusive) VALUES (?,?,?)",v,start.plusDays(i),start.plusDays(10+i));
                ids[i]=jdbc.queryForObject("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version=?",Long.class,v);
                jdbc.update("INSERT INTO fixed_deposit_rate_bands(rate_card_id,minimum_days,maximum_days,annual_rate) VALUES (?,7,30,4.1250)",ids[i]);
            }
            var gate=new CyclicBarrier(2);
            Callable<Integer> first=()->approve(service,tx,admin,ids[0],gate);
            Callable<Integer> second=()->approve(service,tx,admin,ids[1],gate);
            var a=pool.submit(first);
            var b=pool.submit(second);
            var results=List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS));
            assertEquals(1,results.stream().filter(r->r==204).count());
            assertEquals(1,results.stream().filter(r->r==409).count());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM fixed_deposit_rate_cards WHERE id IN (?,?) AND approval_status='APPROVED'",Integer.class,ids[0],ids[1]).intValue());
        } finally {
            pool.shutdownNow();
            if(!pool.awaitTermination(30,TimeUnit.SECONDS)) throw new IllegalStateException("Approval workers did not terminate");
            var drafts=jdbc.queryForList("SELECT id FROM fixed_deposit_rate_cards WHERE policy_version IN (?,?) AND approval_status='DRAFT'",Long.class,version+"-0",version+"-1");
            for(long draft:drafts) jdbc.update("DELETE FROM fixed_deposit_rate_bands WHERE rate_card_id=?",draft);
            jdbc.update("DELETE FROM fixed_deposit_rate_cards WHERE policy_version IN (?,?) AND approval_status=\'DRAFT\'",version+"-0",version+"-1");
            jdbc.update("DELETE FROM bank_users WHERE email=? AND NOT EXISTS (SELECT 1 FROM fixed_deposit_rate_cards WHERE approved_by=bank_users.id)",email);
        }
    }
    private int approve(FixedDepositRateApprovalService service,TransactionTemplate tx,long admin,long card,CyclicBarrier gate)throws Exception {
        var jwt=Jwt.withTokenValue("test").header("alg","none").subject(Long.toString(admin)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt,List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            gate.await(10,TimeUnit.SECONDS);
            tx.executeWithoutResult(status->service.approve(card));
            return 204;
        } catch(ResponseStatusException e) {
            return e.getStatusCode().value();
        } finally { SecurityContextHolder.clearContext(); }
    }
}
