package com.bank.cheque;

import com.bank.ledger.LedgerService;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/cheques")
@PreAuthorize("hasRole('ADMIN')")
public class ChequeSettlementController {
    private final ChequeSettlementService service;
    public ChequeSettlementController(ChequeSettlementService service){this.service=service;}
    public record ClearanceRequest(@NotNull @Positive BigDecimal amount){}
    @PostMapping("/{id}/clear")
    public LedgerService.Receipt clear(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,
            @Valid @RequestBody ClearanceRequest request){
        return service.clear(Long.parseLong(jwt.getSubject()),id,request.amount());
    }
}
