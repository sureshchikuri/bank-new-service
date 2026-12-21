package com.bank.ledger;
import java.time.Instant;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
interface LedgerEntryRepository extends JpaRepository<LedgerEntry,Long> {
    Page<LedgerEntry> findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(Long accountId,Instant from,Instant to,Pageable pageable);
}
