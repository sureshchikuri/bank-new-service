package com.bank.card;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CreditCardReconciliationService {
    private final JdbcTemplate jdbc;
    public CreditCardReconciliationService(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Difference(long cardId,BigDecimal outstanding,BigDecimal journalBalance,long missingOrIncorrectEntries){}
    // Internal read-only check. No automatic adjustment of financial balances.
    @Transactional(readOnly=true)
    public List<Difference> differences(long afterId,int limit){
        if(afterId<0 || limit<1 || limit>500)throw new IllegalArgumentException("Invalid reconciliation page");
        return jdbc.query("""
            SELECT card_id,outstanding,journal_balance,invalid_entries FROM (
                SELECT b.id AS card_id,b.outstanding,
                    COALESCE((SELECT SUM(j.amount) FROM credit_card_accounting j JOIN credit_card_purchases p ON p.id=j.purchase_id WHERE p.card_id=b.id),0)
                    + COALESCE((SELECT SUM(j.amount) FROM credit_card_accounting j JOIN credit_card_repayments p ON p.id=j.repayment_id WHERE p.card_id=b.id),0) AS journal_balance,
                    (SELECT COUNT(*) FROM credit_card_purchases p LEFT JOIN credit_card_accounting j ON j.purchase_id=p.id WHERE p.card_id=b.id AND (j.id IS NULL OR j.amount<>p.amount))
                    + (SELECT COUNT(*) FROM credit_card_repayments p LEFT JOIN credit_card_accounting j ON j.repayment_id=p.id WHERE p.card_id=b.id AND (j.id IS NULL OR j.amount<>-p.amount)) AS invalid_entries
                FROM bank_cards b WHERE b.card_type='CREDIT' AND b.id>?
            ) reconciliation WHERE outstanding<>journal_balance OR invalid_entries<>0 ORDER BY card_id LIMIT ?
            """,(rs,n)->new Difference(rs.getLong(1),rs.getBigDecimal(2),rs.getBigDecimal(3),rs.getLong(4)),afterId,limit);
    }
}
