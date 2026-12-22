package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.net.URI;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/fixed-deposits")
@PreAuthorize("hasRole('CUSTOMER')")
public class FixedDepositOpeningController {
    private final FixedDepositOpeningService opening;
    public FixedDepositOpeningController(FixedDepositOpeningService opening){this.opening=opening;}
    public record Request(@NotNull @Positive Long accountId,
        @NotNull @DecimalMin("1000.00") @DecimalMax("10000000.00") @Digits(integer=8,fraction=2) BigDecimal principal,
        @NotNull @Min(7) @Max(3660) Integer tenureDays){}
    public record Receipt(long id){}
    @PostMapping
    public ResponseEntity<Receipt> open(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody Request request){
        long userId;
        try {
            userId=Long.parseLong(jwt.getSubject());
            if(userId<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(!key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid idempotency key");
        long id=opening.open(userId,request.accountId(),request.principal(),request.tenureDays(),
            key,LocalDate.now(ZoneId.of("Asia/Kolkata")));
        return ResponseEntity.created(URI.create("/api/fixed-deposits/"+id)).body(new Receipt(id));
    }
}
