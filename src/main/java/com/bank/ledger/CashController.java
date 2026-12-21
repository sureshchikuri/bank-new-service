package com.bank.ledger;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/cash")
@PreAuthorize("hasRole('ADMIN')")
public class CashController {
    private final LedgerService ledger;
    public CashController(LedgerService ledger){this.ledger=ledger;}
    public record CashRequest(@NotNull @Positive Long accountId,
        @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount){}
    @PostMapping("/deposit")
    public LedgerService.Receipt deposit(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody CashRequest r){
        return ledger.cash(Long.parseLong(jwt.getSubject()),LedgerService.Operation.DEPOSIT,r.accountId(),r.amount(),key);
    }
    @PostMapping("/withdraw")
    public LedgerService.Receipt withdraw(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody CashRequest r){
        return ledger.cash(Long.parseLong(jwt.getSubject()),LedgerService.Operation.WITHDRAW,r.accountId(),r.amount(),key);
    }
}
