package com.bank.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transactions")
public class LedgerController {
    private final LedgerService ledger;
    public LedgerController(LedgerService ledger){this.ledger=ledger;}
    public record TransferRequest(@NotNull @Positive Long sourceAccountId,
        @NotNull @Positive Long destinationAccountId,
        @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount){}
    @PostMapping("/transfer")
    @PreAuthorize("hasRole('CUSTOMER')")
    public LedgerService.Receipt transfer(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody TransferRequest request){
        return ledger.execute(Long.parseLong(jwt.getSubject()),LedgerService.Operation.TRANSFER,
            request.sourceAccountId(),request.destinationAccountId(),request.amount(),key);
    }
}
