package com.bank.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "bank_users")
public class BankUser {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true, length = 254)
    private String email;
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;
    @Column(nullable = false, length = 32)
    private String role = "CUSTOMER";
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name="failed_logins", nullable=false)
    private int failedLogins;
    @Column(name="locked_until")
    private Instant lockedUntil;

    boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }
    void recordFailure(Instant now) {
        if (isLocked(now)) return;
        if (lockedUntil != null) clearFailures();
        if (++failedLogins >= 5) lockedUntil = now.plusSeconds(900);
    }
    void clearFailures() { failedLogins = 0; lockedUntil = null; }

    protected BankUser() {}
    public BankUser(String email, String passwordHash) {
        this.email = email;
        this.passwordHash = passwordHash;
    }
    public Long getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    void replacePasswordHash(String hash) { this.passwordHash = java.util.Objects.requireNonNull(hash); clearFailures(); }
    public void activate() { enabled = true; }
}
