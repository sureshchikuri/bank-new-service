package com.bank.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="auth_challenges")
class AuthChallenge {
    @Id @Column(name="user_id") Long userId;
    @Column(nullable=false,length=16) String purpose;
    @Column(name="code_hash",nullable=false,length=100) String codeHash;
    @Column(name="expires_at",nullable=false) Instant expiresAt;
    @Column(name="issued_at",nullable=false) Instant issuedAt;
    @Column(nullable=false) int attempts;
    protected AuthChallenge() {}
}
