package com.bank.ledger;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="transaction_requests")
class TransactionRequest {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) Long id;
    @Column(name="user_id",nullable=false) Long userId;
    @Column(name="idempotency_key",nullable=false,length=80) String key;
    @Column(name="request_hash",nullable=false,length=64,columnDefinition="CHAR(64)") String hash;
    @Column(name="created_at",nullable=false) Instant createdAt=Instant.now();
    protected TransactionRequest(){}
    TransactionRequest(long userId,String key,String hash){this.userId=userId;this.key=key;this.hash=hash;}
}
