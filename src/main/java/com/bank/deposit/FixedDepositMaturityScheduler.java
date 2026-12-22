package com.bank.deposit;

import java.time.LocalDate;
import java.time.ZoneId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="bank.fixed-deposit.maturity.enabled",havingValue="true")
public class FixedDepositMaturityScheduler {
    private static final Logger log=LoggerFactory.getLogger(FixedDepositMaturityScheduler.class);
    private static final int PAGE_SIZE=100;
    private final JdbcTemplate jdbc;
    private final FixedDepositMaturityService maturity;
    public FixedDepositMaturityScheduler(JdbcTemplate jdbc,FixedDepositMaturityService maturity){
        this.jdbc=jdbc;this.maturity=maturity;
    }
    record Candidate(long id,long userId){}
    record BatchResult(long succeeded,long failed){}
    @Scheduled(cron="${bank.fixed-deposit.maturity.cron:0 0 2 * * *}",zone="Asia/Kolkata")
    public void runDaily(){
        var result=process(LocalDate.now(ZoneId.of("Asia/Kolkata")));
        log.info("Fixed deposit maturity run completed: succeeded={}, failed={}",result.succeeded(),result.failed());
    }
    // No enclosing transaction: each settlement commits or rolls back independently.
    BatchResult process(LocalDate date){
        long cursor=0,succeeded=0,failed=0;
        while(true){
            var page=jdbc.query("""
                SELECT f.id,c.user_id FROM fixed_deposits f
                JOIN bank_accounts a ON a.id=f.account_id
                JOIN customers c ON c.id=a.customer_id
                WHERE f.status='ACTIVE' AND f.matures_on<=? AND f.id>?
                ORDER BY f.id LIMIT ?
                """,(rs,n)->new Candidate(rs.getLong(1),rs.getLong(2)),date,cursor,PAGE_SIZE);
            if(page.isEmpty())break;
            for(var candidate:page){
                cursor=candidate.id();
                try {
                    maturity.settle(candidate.userId(),candidate.id(),date);
                    succeeded++;
                } catch(RuntimeException e){
                    failed++;
                    log.warn("Fixed deposit maturity settlement failed: depositId={}, errorType={}",
                        candidate.id(),e.getClass().getSimpleName());
                }
            }
            if(page.size()<PAGE_SIZE)break;
        }
        return new BatchResult(succeeded,failed);
    }
}
