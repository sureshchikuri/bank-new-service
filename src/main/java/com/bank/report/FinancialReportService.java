package com.bank.report;
import java.time.LocalDate;
import java.time.ZoneId;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinancialReportService {
    private final JdbcTemplate jdbc;
    public FinancialReportService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public enum Report {
        ACCOUNTS("SELECT id,account_type,status,balance FROM bank_accounts WHERE id>? ORDER BY id LIMIT ?","id,type,status,balance"),
        DEPOSITS("SELECT id,account_id,status,principal,annual_rate,matures_on FROM fixed_deposits WHERE id>? ORDER BY id LIMIT ?","id,account_id,status,principal,annual_rate,matures_on"),
        LOANS("SELECT l.id,l.account_id,l.status,l.principal,COALESCE(SUM(CASE WHEN i.status IN ('PENDING','OVERDUE') THEN i.principal ELSE 0 END),0),COALESCE(SUM(CASE WHEN i.status='OVERDUE' THEN i.amount ELSE 0 END),0) FROM loans l LEFT JOIN loan_installments i ON i.loan_id=l.id WHERE l.id>? GROUP BY l.id,l.account_id,l.status,l.principal ORDER BY l.id LIMIT ?","id,account_id,status,principal,outstanding_principal,overdue_amount"),
        CREDIT_CARDS("SELECT id,account_id,status,credit_limit,outstanding FROM bank_cards WHERE card_type='CREDIT' AND id>? ORDER BY id LIMIT ?","id,account_id,status,credit_limit,outstanding"),
        TRANSACTIONS("SELECT id,transaction_id,account_id,amount,created_at FROM ledger_entries WHERE id>? AND created_at>=? AND created_at<? ORDER BY id LIMIT ?","posting_id,transaction_id,account_id,signed_amount,created_at");
        final String sql,header;
        Report(String sql,String header){this.sql=sql;this.header=header;}
    }
    @Transactional(readOnly=true)
    public String export(long admin,Report report,long afterId,int limit,LocalDate from,LocalDate to){
        if(admin<=0 || jdbc.query("SELECT id FROM bank_users WHERE id=? AND role='ADMIN'",(rs,n)->rs.getLong(1),admin).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(report==null || afterId<0 || limit<1 || limit>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Object[] args={afterId,limit};
        if(report==Report.TRANSACTIONS){
            if(from==null || to==null || to.isBefore(from) || from.plusDays(30).isBefore(to) || from.getYear()<2000 || to.getYear()>9998)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            var zone=ZoneId.of("Asia/Kolkata");
            args=new Object[]{afterId,Timestamp.from(from.atStartOfDay(zone).toInstant()),Timestamp.from(to.plusDays(1).atStartOfDay(zone).toInstant()),limit};
        }
        List<String> rows=jdbc.query(report.sql,(rs,n)->{
            var line=new StringBuilder();
            for(int i=1;i<=rs.getMetaData().getColumnCount();i++){
                if(i>1)line.append(',');
                line.append(csv(rs.getString(i)));
            }
            return line.toString();
        },args);
        return report.header+"\r\n"+(rows.isEmpty()?"":String.join("\r\n",rows)+"\r\n");
    }
    static String csv(String value){
        if(value==null)return "";
        // Preserve signed numeric values; neutralize spreadsheet formulas in other cells.
        if(!value.matches("-?[0-9]+(\\.[0-9]+)?") && value.stripLeading().matches("(?s)^[=+@-].*"))value="'"+value;
        return "\""+value.replace("\"","\"\"")+"\"";
    }
}
