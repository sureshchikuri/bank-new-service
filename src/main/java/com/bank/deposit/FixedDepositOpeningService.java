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
public class FixedDepositOpeningService {
    private final JdbcTemplate jdbc;
    private final FixedDepositOpeningRequests requests;
    private final FixedDepositFundingValidation funding;
    private final LedgerService ledger;

    public FixedDepositOpeningService(JdbcTemplate jdbc, FixedDepositOpeningRequests requests,
            FixedDepositFundingValidation funding, LedgerService ledger) {
        this.jdbc=jdbc;
        this.requests=requests;
        this.funding=funding;
        this.ledger=ledger;
    }

    // Internal orchestration; caller must derive userId from authenticated identity.
    @Transactional
    public long open(long userId,long accountId,BigDecimal principal,int tenureDays,
                     String key,LocalDate opening) {
        // Match ledger principal-first lock ordering before any reservation/account locks.
        if(jdbc.query("SELECT id FROM bank_users WHERE id=? FOR UPDATE",
                (rs,n)->rs.getLong(1),userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var reservation=requests.reserve(userId,key,accountId,principal,tenureDays,opening);
        if(reservation.fixedDepositId()!=null) return reservation.fixedDepositId();
        LocalDate maturity=opening.plusDays(tenureDays);
        var validated=funding.lockAndValidate(userId,accountId,principal,opening,maturity);
        var receipt=ledger.fundFixedDeposit(userId,accountId,principal,UUID.randomUUID().toString());
        if(jdbc.update("""
            INSERT INTO fixed_deposits(account_id,principal,annual_rate,opened_on,matures_on,funding_transaction_id,rate_card_id)
            VALUES (?,?,?,?,?,?,?)
            """,accountId,principal,validated.quote().annualRate(),opening,maturity,receipt.transactionId(),validated.quote().rateCardId())!=1)
            throw new IllegalStateException("Fixed deposit creation failed");
        Long depositId=jdbc.queryForObject("SELECT id FROM fixed_deposits WHERE funding_transaction_id=?",
                Long.class,receipt.transactionId());
        if(depositId==null)throw new IllegalStateException("Fixed deposit reference missing");
        requests.complete(userId,reservation.id(),depositId);
        return depositId;
    }
}
