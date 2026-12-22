package com.bank.loan;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods=false)
@EnableScheduling
@ConditionalOnProperty(name="bank.loan.overdue.enabled",havingValue="true")
public class LoanOverdueScheduler {
    private final JdbcTemplate jdbc;
    public LoanOverdueScheduler(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Scheduled(cron="${bank.loan.overdue.cron:0 15 2 * * *}",zone="Asia/Kolkata")
    public void run(){markOverdue(LocalDate.now(ZoneId.of("Asia/Kolkata")));}
    public int markOverdue(LocalDate date){
        if(date==null)throw new IllegalArgumentException("Business date required");
        int total=0,changed;
        do {
            changed=jdbc.update("""
                UPDATE loan_installments SET status='OVERDUE'
                WHERE status='PENDING' AND due_date<? ORDER BY due_date,id LIMIT 500
                """,date);
            total+=changed;
        } while(changed==500);
        return total;
    }
}
