package com.bank.card;
import java.math.BigDecimal;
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
@RequestMapping("/api/admin/cards")
@PreAuthorize("hasRole('ADMIN')")
@ConditionalOnProperty(name="bank.card.issuance.enabled",havingValue="true")
public class CardIssuanceController {
    private final CardIssuanceService service;
    public CardIssuanceController(CardIssuanceService service){this.service=service;}
    public record Request(@Positive long ownerId,@Positive long accountId,@NotNull Card.Type type,
        @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal dailyLimit,
        @NotNull @PositiveOrZero @Digits(integer=17,fraction=2) BigDecimal creditLimit){}
    @PostMapping
    public CardIssuanceService.Receipt issue(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request request){
        long admin;
        try {
            admin=Long.parseLong(jwt.getSubject());
            if(admin<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        return service.issue(admin,request.ownerId(),request.accountId(),request.type(),request.dailyLimit(),request.creditLimit(),key);
    }
}
