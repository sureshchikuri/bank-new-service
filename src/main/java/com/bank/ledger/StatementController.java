package com.bank.ledger;

import com.bank.account.BankAccountRepository;
import com.bank.customer.CustomerRepository;
import java.math.BigDecimal;
import java.time.Instant;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/accounts")
public class StatementController {
    private final BankAccountRepository accounts;
    private final CustomerRepository customers;
    private final LedgerEntryRepository entries;
    public StatementController(BankAccountRepository accounts,CustomerRepository customers,LedgerEntryRepository entries){
        this.accounts=accounts;this.customers=customers;this.entries=entries;
    }
    public record Posting(Long id,Long transactionId,BigDecimal amount,Instant createdAt){}
    @GetMapping("/{id}/statement")
    @PreAuthorize("hasRole('CUSTOMER')")
    public Page<Posting> statement(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,
        @RequestParam Instant from,@RequestParam Instant to,
        @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        if(!from.isBefore(to)||page<0||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var customer=customers.findByUserId(Long.parseLong(jwt.getSubject()))
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        accounts.findByIdAndCustomerId(id,customer.getId())
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return entries.findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(id,from,to,
            PageRequest.of(page,size,Sort.by(Sort.Direction.DESC,"createdAt","id")))
            .map(e->new Posting(e.id,e.transactionId,e.amount,e.createdAt));
    }
}
