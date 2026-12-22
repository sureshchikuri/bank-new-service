package com.bank.deposit;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FixedDepositMaturityService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public FixedDepositMaturityService(JdbcTemplate jdbc,LedgerService ledger){
        this.jdbc=jdbc;this.ledger=ledger;
    }
    public record Settlement(long depositId,long transactionId,BigDecimal amount){}
    private record Contract(long accountId,BigDecimal principal,BigDecimal rate,LocalDate opened,
        LocalDate maturity,String status,Long transactionId,BigDecimal payout){}
    // Internal only. Caller supplies trusted bank business date, never a customer date.
    @Transactional
    public Settlement settle(long userId,long depositId,LocalDate businessDate){
        if(userId<=0 || depositId<=0 || businessDate==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // Match ledger and opening principal-first lock order.
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var rows=jdbc.query("""
            SELECT f.account_id,f.principal,f.annual_rate,f.opened_on,f.matures_on,
                f.status,f.payout_transaction_id,f.payout_amount
            FROM fixed_deposits f JOIN bank_accounts a ON a.id=f.account_id
            JOIN customers c ON c.id=a.customer_id
            WHERE f.id=? AND c.user_id=? FOR UPDATE
            """,(rs,n)->new Contract(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3),
                rs.getObject(4,LocalDate.class),rs.getObject(5,LocalDate.class),rs.getString(6),
                rs.getObject(7,Long.class),rs.getBigDecimal(8)),depositId,userId);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var contract=rows.getFirst();
        if("REDEEMED".equals(contract.status()))
            return new Settlement(depositId,contract.transactionId(),contract.payout());
        if(!"ACTIVE".equals(contract.status()) || businessDate.isBefore(contract.maturity()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Deposit not eligible for maturity settlement");
        BigDecimal amount=FixedDepositMaturityCalculator.payout(contract.principal(),contract.rate(),
            contract.opened(),contract.maturity());
        var receipt=ledger.payFixedDeposit(userId,contract.accountId(),amount,UUID.randomUUID().toString());
        if(jdbc.update("""
            UPDATE fixed_deposits SET status='REDEEMED',payout_transaction_id=?,payout_amount=?,version=version+1
            WHERE id=? AND status='ACTIVE'
            """,receipt.transactionId(),amount,depositId)!=1)
            throw new IllegalStateException("Fixed deposit settlement failed");
        return new Settlement(depositId,receipt.transactionId(),amount);
    }
}
