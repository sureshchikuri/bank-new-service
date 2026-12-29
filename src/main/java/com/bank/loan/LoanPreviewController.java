package com.bank.loan;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@PreAuthorize("hasRole('CUSTOMER')")
@ConditionalOnProperty(name="bank.loan.application.enabled",havingValue="true")
public class LoanPreviewController {
    private final ApprovedLoanPolicyService policies;

    public LoanPreviewController(ApprovedLoanPolicyService policies) {
        this.policies = policies;
    }

    public record Request(@NotNull Loan.Type type,
                          @NotNull @Positive @Digits(integer=17,fraction=2) BigDecimal principal,
                          @Min(1) @Max(600) int tenureMonths) {}
    public record Preview(BigDecimal annualRate, BigDecimal emi) {}

    @PostMapping("/api/loans/preview")
    public Preview preview(@Valid @RequestBody Request request) {
        try {
            var rate = policies.quote(request.type(), request.principal(), request.tenureMonths(),
                LocalDate.now(ZoneId.of("Asia/Kolkata"))).annualRate();
            return new Preview(rate, LoanEmiCalculator.monthly(request.principal(), rate, request.tenureMonths()));
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "No applicable loan policy", e);
        }
    }
}
