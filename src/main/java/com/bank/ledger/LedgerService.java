package com.bank.ledger;

import com.bank.account.*;
import com.bank.customer.CustomerRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Service
public class LedgerService {
    private final BankAccountRepository accounts;
    private final CustomerRepository customers;
    private final TransactionRequestRepository requests;
    private final LedgerEntryRepository entries;
    private final EntityManager em;
    public LedgerService(BankAccountRepository accounts,CustomerRepository customers,
            TransactionRequestRepository requests,LedgerEntryRepository entries,EntityManager em){
        this.accounts=accounts;this.customers=customers;this.requests=requests;this.entries=entries;this.em=em;
    }
    public enum Operation { DEPOSIT, WITHDRAW, TRANSFER }
    public record Receipt(Long transactionId){}
    private ResponseStatusException error(HttpStatus status){return new ResponseStatusException(status);}
    private BankAccount lock(long id){return accounts.lockById(id).orElseThrow(()->error(HttpStatus.NOT_FOUND));}
    private String hash(String value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private String fingerprint(String purpose, Operation operation, long source, Long target, BigDecimal amount) {
        return hash(purpose+operation+":"+source+":"+target+":"+amount.toPlainString());
    }

    // A matching committed reservation proves settlement because postings and the reservation
    // are written atomically. A missing or mismatched reservation proves nothing about failure.
    @Transactional(readOnly=true)
    public Receipt transferReceipt(long userId,long source,String destinationNumber,BigDecimal amount,String key) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{1,80}") || source<=0
            || destinationNumber==null || !destinationNumber.matches("[0-9]{12}")
            || amount==null || amount.signum()<=0) throw error(HttpStatus.BAD_REQUEST);
        try{amount=amount.setScale(2,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw error(HttpStatus.BAD_REQUEST);}
        if(amount.precision()>19) throw error(HttpStatus.BAD_REQUEST);
        var customer=customers.findByUserId(userId).orElseThrow(()->error(HttpStatus.NOT_FOUND));
        var account=accounts.findById(source).orElseThrow(()->error(HttpStatus.NOT_FOUND));
        if(!account.getCustomerId().equals(customer.getId())) throw error(HttpStatus.NOT_FOUND);
        // Match the destination against the original credit posting, not against arbitrary
        // account numbers. A key from another operation cannot recover a transfer.
        var prior=requests.findByUserIdAndKey(userId,key).orElseThrow(()->error(HttpStatus.NOT_FOUND));
        var targets=em.createNativeQuery("""
            SELECT dest.id FROM ledger_entries debit
            JOIN ledger_entries credit ON credit.transaction_id=debit.transaction_id AND credit.posting_number=2
            JOIN bank_accounts dest ON dest.id=credit.account_id
            WHERE debit.transaction_id=:transaction AND debit.posting_number=1 AND debit.account_id=:source
                AND dest.account_number=:number AND dest.id<>:source
            """).setParameter("transaction",prior.id).setParameter("source",source)
            .setParameter("number",destinationNumber).getResultList();
        if(targets.size()!=1) throw error(HttpStatus.NOT_FOUND);
        long target=((Number)targets.getFirst()).longValue();
        String expected=fingerprint("",Operation.TRANSFER,source,target,amount);
        if(!prior.hash.equals(expected)) throw error(HttpStatus.NOT_FOUND);
        return new Receipt(prior.id);
    }

    @Transactional
    public Receipt execute(long userId,Operation operation,long accountId,Long destination,BigDecimal amount,String key){
        return executeInternal(userId,operation,accountId,destination,amount,key,false,"");
    }
    @Transactional
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public Receipt cash(long userId,Operation operation,long accountId,BigDecimal amount,String key){
        if(operation!=Operation.DEPOSIT && operation!=Operation.WITHDRAW) throw error(HttpStatus.BAD_REQUEST);
        return executeInternal(userId,operation,accountId,null,amount,key,true,"");
    }
    // Internal only: caller must create the fixed deposit and complete its reservation
    // in the same transaction. Never expose this as a customer cash endpoint.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt fundFixedDeposit(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.WITHDRAW,accountId,null,amount,internalKey,false,"FD_FUNDING:");
    }
    // Internal only: settlement must update the deposit in the same transaction.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt payFixedDeposit(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.DEPOSIT,accountId,null,amount,internalKey,false,"FD_PAYOUT:");
    }
    // Internal only: loan activation and schedule persistence must share this transaction.
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt disburseLoan(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.DEPOSIT,accountId,null,amount,internalKey,false,"LOAN_DISBURSEMENT:");
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt repayLoan(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.WITHDRAW,accountId,null,amount,internalKey,false,"LOAN_REPAYMENT:");
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt purchaseWithDebitCard(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.WITHDRAW,accountId,null,amount,internalKey,false,"DEBIT_CARD_PURCHASE:");
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Receipt repayCreditCard(long userId,long accountId,BigDecimal amount,String internalKey){
        return executeInternal(userId,Operation.WITHDRAW,accountId,null,amount,internalKey,false,"CREDIT_CARD_REPAYMENT:");
    }
    private Receipt executeInternal(long userId,Operation operation,long accountId,Long destination,BigDecimal amount,String key,boolean teller,String internalPurpose){
        if(operation==null || amount==null || amount.signum()<=0 || key==null || !key.matches("[A-Za-z0-9_-]{1,80}")
            || accountId<=0 || (operation==Operation.TRANSFER ? destination==null || destination<=0 || destination==accountId : destination!=null))
            throw error(HttpStatus.BAD_REQUEST);
        try{amount=amount.setScale(2,RoundingMode.UNNECESSARY);}catch(ArithmeticException e){throw error(HttpStatus.BAD_REQUEST);}
        if(amount.precision()>19) throw error(HttpStatus.BAD_REQUEST);
        // Serialize requests for a principal before acquiring account locks.
        if(em.createNativeQuery("SELECT id FROM bank_users WHERE id = :id FOR UPDATE").setParameter("id",userId).getResultList().isEmpty())
            throw error(HttpStatus.FORBIDDEN);
        // Recovery reservations are serialized by the same user lock. A cancelled key
        // cannot settle later, even when an earlier browser request arrives late.
        var recovery=em.createNativeQuery("""
            SELECT state FROM transfer_recovery WHERE user_id=:user AND idempotency_key=:key
            """).setParameter("user",userId).setParameter("key",key).getResultList();
        boolean acknowledged=!recovery.isEmpty() && "ACKNOWLEDGED".equals(recovery.getFirst());
        if(!recovery.isEmpty()) {
            if("CANCELLED".equals(recovery.getFirst()) || operation!=Operation.TRANSFER || !internalPurpose.isEmpty())
                throw error(HttpStatus.CONFLICT);
            // Acknowledged records may have had their payload redacted. Only their original
            // ledger fingerprint can authorize a replay; they can never authorize a new posting.
            if(!acknowledged) {
            var matching=em.createNativeQuery("""
                SELECT r.id FROM transfer_recovery r JOIN bank_accounts dest ON dest.account_number=r.destination_number
                WHERE r.user_id=:user AND r.idempotency_key=:key AND r.source_account_id=:source
                    AND dest.id=:target AND r.amount=:amount
                """).setParameter("user",userId).setParameter("key",key).setParameter("source",accountId)
                .setParameter("target",destination).setParameter("amount",amount).getResultList();
            if(matching.isEmpty()) throw error(HttpStatus.CONFLICT);
            }
        }
        String fingerprint=fingerprint(internalPurpose,operation,accountId,destination,amount);
        var prior=requests.findByUserIdAndKey(userId,key);
        if(prior.isPresent()){
            if(!prior.get().hash.equals(fingerprint)) throw error(HttpStatus.CONFLICT);
            return new Receipt(prior.get().id);
        }
        if(acknowledged) throw error(HttpStatus.CONFLICT);
        var customer=teller?null:customers.findByUserId(userId).orElseThrow(()->error(HttpStatus.NOT_FOUND));
        BankAccount source;
        BankAccount target=null;
        if(destination!=null && destination<accountId){target=lock(destination);source=lock(accountId);}
        else{source=lock(accountId);if(destination!=null)target=lock(destination);}
        if(!teller && !source.getCustomerId().equals(customer.getId()))throw error(HttpStatus.NOT_FOUND);
        // External cash credits require a trusted funding integration, not customer self-credit.
        if(!teller && internalPurpose.isEmpty() && operation!=Operation.TRANSFER)throw error(HttpStatus.FORBIDDEN);
        BigDecimal delta=operation==Operation.DEPOSIT?amount:amount.negate();
        try{source.post(delta);if(target!=null)target.post(amount);}
        catch(IllegalStateException|ArithmeticException e){throw error(HttpStatus.CONFLICT);}
        var request=requests.saveAndFlush(new TransactionRequest(userId,key,fingerprint));
        entries.save(new LedgerEntry(request.id,1,source.getId(),delta));
        entries.save(new LedgerEntry(request.id,2,target==null?null:target.getId(),delta.negate()));
        return new Receipt(request.id);
    }
}
