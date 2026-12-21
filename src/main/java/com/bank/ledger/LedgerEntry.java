package com.bank.ledger;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name="ledger_entries")
class LedgerEntry {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(name="transaction_id",nullable=false) Long transactionId;
    @Column(name="posting_number",nullable=false) int postingNumber;
    @Column(name="account_id") Long accountId;
    @Column(nullable=false,precision=19,scale=2) BigDecimal amount;
    @Column(name="created_at",nullable=false) Instant createdAt=Instant.now();
    protected LedgerEntry(){}
    LedgerEntry(Long transactionId,int postingNumber,Long accountId,BigDecimal amount){
        this.transactionId=transactionId;this.postingNumber=postingNumber;this.accountId=accountId;this.amount=amount;
    }
}
