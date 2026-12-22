package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/loans")
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.loan.application.enabled",havingValue="true")
public class LoanApplicationController {
    private final IdempotentLoanApplicationService applications;
    public LoanApplicationController(IdempotentLoanApplicationService applications){this.applications=applications;}
    public record Request(@NotNull @Positive Long accountId,@NotNull Loan.Type type,
        @NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal principal,
        @NotNull @Min(1) @Max(600) Integer tenureMonths){}
    public record Receipt(long id){}
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Receipt apply(@AuthenticationPrincipal Jwt jwt,@RequestHeader("Idempotency-Key") String key,
        @Valid @RequestBody Request request){
        long userId;
        try {
            userId=Long.parseLong(jwt.getSubject());
            if(userId<=0)throw new NumberFormatException();
        } catch(NumberFormatException e){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
        if(!key.matches("[A-Za-z0-9._:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return new Receipt(applications.apply(userId,request.accountId(),request.type(),request.principal(),
            request.tenureMonths(),key,LocalDate.now(ZoneId.of("Asia/Kolkata"))));
    }
}
