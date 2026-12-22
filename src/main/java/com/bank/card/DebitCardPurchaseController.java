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
@ConditionalOnProperty(name="bank.card.debit-purchase.enabled",havingValue="true")
public class DebitCardPurchaseController {
    private final DebitCardPurchaseService purchases;
    public DebitCardPurchaseController(DebitCardPurchaseService purchases){this.purchases=purchases;}
    public record Request(@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount,
        @NotNull @Pattern(regexp="[0-9]{4}") String pin){
        @Override public String toString(){return "PurchaseRequest[REDACTED]";}
    }
    @PostMapping("/{id}/debit-purchases")
    public DebitCardPurchaseService.Receipt purchase(@AuthenticationPrincipal Jwt jwt,@PathVariable long id,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request request){
        long user;
        try{user=Long.parseLong(jwt.getSubject());if(user<=0)throw new NumberFormatException();}
        catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(id<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return purchases.purchase(user,id,request.amount(),key,request.pin(),LocalDate.now(ZoneId.of("Asia/Kolkata")));
    }
}
