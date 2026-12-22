package com.bank.card;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/cards")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.card.credit.enabled",havingValue="true")
public class CreditCardController {
    private final CreditCardPurchaseService purchases;
    private final CreditCardRepaymentService repayments;
    public CreditCardController(CreditCardPurchaseService purchases,CreditCardRepaymentService repayments){this.purchases=purchases;this.repayments=repayments;}
    public record Purchase(@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount,
        @NotNull @Pattern(regexp="[0-9]{4}") String pin){
        @Override public String toString(){return "Purchase[REDACTED]";}
    }
    public record Repayment(@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount){}
    private long user(Jwt jwt){
        try{long id=Long.parseLong(jwt.getSubject());if(id<=0)throw new NumberFormatException();return id;}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    }
    private LocalDate today(){return LocalDate.now(ZoneId.of("Asia/Kolkata"));}
    @PostMapping("/{id}/credit-purchases")
    public CreditCardPurchaseService.Receipt purchase(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Purchase request){
        return purchases.purchase(user(jwt),id,request.amount(),key,request.pin(),today());
    }
    @PostMapping("/{id}/credit-repayments")
    public CreditCardRepaymentService.Receipt repay(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,@RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Repayment request){
        return repayments.repay(user(jwt),id,request.amount(),key,today());
    }
}
