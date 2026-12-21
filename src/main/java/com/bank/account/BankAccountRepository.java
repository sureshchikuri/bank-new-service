package com.bank.account;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface BankAccountRepository extends JpaRepository<BankAccount,Long> {
    Page<BankAccount> findByCustomerId(Long customerId,Pageable pageable);
    Optional<BankAccount> findByIdAndCustomerId(Long id,Long customerId);
    boolean existsByAccountNumber(String accountNumber);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from BankAccount a where a.id=:id")
    Optional<BankAccount> lockById(@Param("id") Long id);
}
