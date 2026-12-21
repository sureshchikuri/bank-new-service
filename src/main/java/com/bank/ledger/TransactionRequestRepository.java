package com.bank.ledger;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
interface TransactionRequestRepository extends JpaRepository<TransactionRequest,Long> {
    Optional<TransactionRequest> findByUserIdAndKey(Long userId,String key);
}
