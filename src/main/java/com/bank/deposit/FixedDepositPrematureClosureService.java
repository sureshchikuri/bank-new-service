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
public class FixedDepositPrematureClosureService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    private final ApprovedFixedDepositPrematurePolicy policy;
    public FixedDepositPrematureClosureService(JdbcTemplate jdbc,LedgerService ledger,
            ApprovedFixedDepositPrematurePolicy policy){
        this.jdbc=jdbc;this.ledger=ledger;this.policy=policy;
    }
    public record Receipt(long depositId,long transactionId,BigDecimal amount){}
    private record Contract(long accountId,BigDecimal principal,BigDecimal rate,LocalDate opened,
        LocalDate maturity,String status,Long transactionId,BigDecimal payout,Long cardId){}
    // Internal only: authenticated owner and trusted business date must be supplied by caller.
    @Transactional
    public Receipt close(long userId,long depositId,LocalDate date){
        if(userId<=0 || depositId<=0 || date==null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var contract=owned(userId,depositId,true);
        if("CLOSED_EARLY".equals(contract.status()))
            return new Receipt(depositId,contract.transactionId(),contract.payout());
        var quote=calculate(contract,date);
        var receipt=ledger.payFixedDeposit(userId,contract.accountId(),quote.payout(),UUID.randomUUID().toString());
        if(jdbc.update("""
            UPDATE fixed_deposits SET status='CLOSED_EARLY',payout_transaction_id=?,payout_amount=?,version=version+1
            WHERE id=? AND status='ACTIVE'
            """,receipt.transactionId(),quote.payout(),depositId)!=1)
            throw new IllegalStateException("Premature closure settlement failed");
        return new Receipt(depositId,receipt.transactionId(),quote.payout());
    }

    public record Preview(LocalDate businessDate, BigDecimal penaltyPoints, BigDecimal penalty,
                          BigDecimal effectiveAnnualRate, BigDecimal interest, BigDecimal payout) {}

    @Transactional(readOnly=true)
    public Preview preview(long userId, long depositId, LocalDate date) {
        return calculate(owned(userId,depositId,false), date);
    }

    private Contract owned(long userId, long depositId, boolean lock) {
        var rows=jdbc.query("""
            SELECT f.account_id,f.principal,f.annual_rate,f.opened_on,f.matures_on,
                f.status,f.payout_transaction_id,f.payout_amount,f.rate_card_id
            FROM fixed_deposits f JOIN bank_accounts a ON a.id=f.account_id
            JOIN customers c ON c.id=a.customer_id
            WHERE f.id=? AND c.user_id=?
            """ + (lock ? " FOR UPDATE" : ""),(rs,n)->new Contract(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3),
                rs.getObject(4,LocalDate.class),rs.getObject(5,LocalDate.class),rs.getString(6),
                rs.getObject(7,Long.class),rs.getBigDecimal(8),rs.getObject(9,Long.class)),depositId,userId);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.getFirst();
    }

    private Preview calculate(Contract contract, LocalDate date) {
        if(!"ACTIVE".equals(contract.status()) || date.isBefore(contract.opened()) || !date.isBefore(contract.maturity()))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Deposit not eligible for premature closure");
        if(contract.cardId()==null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Original approved policy unavailable");
        ApprovedFixedDepositPrematurePolicy.Terms terms;
        try {terms=policy.terms(contract.cardId(),contract.opened(),date);}
        catch(IllegalStateException e){
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Approved premature closure terms unavailable",e);
        }
        var quote=FixedDepositPrematureCalculator.quote(contract.principal(),contract.rate(),
            terms.applicableRate(),terms.penaltyPoints(),contract.opened(),contract.maturity(),date);
        var beforePenalty=FixedDepositPrematureCalculator.quote(contract.principal(),contract.rate(),
            terms.applicableRate(),BigDecimal.ZERO,contract.opened(),contract.maturity(),date);
        return new Preview(date,terms.penaltyPoints(),beforePenalty.payout().subtract(quote.payout()),
            quote.effectiveAnnualRate(),quote.interest(),quote.payout());
    }
}
