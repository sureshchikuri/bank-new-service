package com.bank.auth;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankUserRepository extends JpaRepository<BankUser, Long> {
    Optional<BankUser> findByEmail(String email);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select u from BankUser u where u.email = :email")
    Optional<BankUser> lockByEmail(@org.springframework.data.repository.query.Param("email") String email);
    boolean existsByEmail(String email);
}
