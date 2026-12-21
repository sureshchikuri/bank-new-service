package com.bank.cheque;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChequeSettlementService {
    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    public ChequeSettlementService(JdbcTemplate jdbc,LedgerService ledger){this.jdbc=jdbc;this.ledger=ledger;}
    private static class InsufficientFundsReturn extends ResponseStatusException {
        InsufficientFundsReturn(){super(HttpStatus.CONFLICT,"Cheque returned: insufficient funds");}
    }
    private record Cheque(long accountId,String status,Long transactionId,BigDecimal amount){}
    @Transactional(noRollbackFor=InsufficientFundsReturn.class)
    @PreAuthorize("hasRole('ADMIN')")
    public LedgerService.Receipt clear(long adminId,long id,BigDecimal amount){
        if(amount==null || amount.signum()<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try{amount=amount.setScale(2,RoundingMode.UNNECESSARY);}
        catch(ArithmeticException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
        if(amount.precision()>19)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        // Match ledger principal-first locking order.
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),adminId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var rows=jdbc.query("SELECT b.account_id,q.status,q.settlement_transaction_id,q.settlement_amount FROM cheques q JOIN cheque_books b ON b.id=q.book_id WHERE q.id=? AND b.status='ISSUED' FOR UPDATE",
            (rs,n)->new Cheque(rs.getLong(1),rs.getString(2),rs.getObject(3,Long.class),rs.getBigDecimal(4)),id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var cheque=rows.getFirst();
        if("CLEARED".equals(cheque.status()) && amount.compareTo(cheque.amount())==0)
            return new LedgerService.Receipt(cheque.transactionId());
        if(!"PRESENTED".equals(cheque.status()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        // Lock the account before classifying insufficient funds; do not classify frozen accounts as insufficient funds.
        var balances=jdbc.query("SELECT balance FROM bank_accounts WHERE id=? AND status='ACTIVE' FOR UPDATE",
            (rs,n)->rs.getBigDecimal(1),cheque.accountId());
        if(!balances.isEmpty() && balances.getFirst().compareTo(amount)<0){
            if(jdbc.update("UPDATE cheques SET status='BOUNCED',version=version+1 WHERE id=? AND status='PRESENTED'",id)!=1)
                throw new IllegalStateException("Cheque return state changed");
            throw new InsufficientFundsReturn();
        }
        // A fresh internal key avoids collisions with client-supplied cash request keys.
        var receipt=ledger.cash(adminId,LedgerService.Operation.WITHDRAW,cheque.accountId(),amount,java.util.UUID.randomUUID().toString());
        if(jdbc.update("UPDATE cheques SET status='CLEARED',settlement_transaction_id=?,settlement_amount=?,version=version+1 WHERE id=? AND status='PRESENTED'",receipt.transactionId(),amount,id)!=1)
            throw new IllegalStateException("Cheque settlement state changed");
        return receipt;
    }
}
