package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@PreAuthorize("hasRole('CUSTOMER')")
public class DepositPreviewController {
    private final ApprovedFixedDepositRateService rates;

    public DepositPreviewController(ApprovedFixedDepositRateService rates) {
        this.rates = rates;
    }

    public record Request(@NotNull @Digits(integer=8, fraction=2) BigDecimal principal,
                          @Min(7) @Max(3660) int tenureDays) {}
    public record Preview(BigDecimal annualRate, LocalDate maturesOn, BigDecimal maturityAmount) {}

    @PostMapping("/api/fixed-deposits/preview")
    public Preview preview(@Valid @RequestBody Request request) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        LocalDate maturity = today.plusDays(request.tenureDays());
        try {
            var rate = rates.quote(request.principal(), today, maturity).annualRate();
            return new Preview(rate, maturity,
                FixedDepositMaturityCalculator.payout(request.principal(), rate, today, maturity));
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Rate unavailable", e);
        }
    }
}
