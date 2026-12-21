package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Initial callable retail product scope. Rates must come from an approved bank rate card. */
public final class FixedDepositPolicy {
    private FixedDepositPolicy() {}
    public static void validate(BigDecimal principal, LocalDate openedOn, LocalDate maturesOn) {
        if (principal == null || principal.compareTo(new BigDecimal("1000")) < 0
            || principal.compareTo(new BigDecimal("10000000")) > 0
            || principal.stripTrailingZeros().scale() > 2
            || openedOn == null || maturesOn == null
            || maturesOn.isBefore(openedOn.plusDays(7))
            || maturesOn.isAfter(openedOn.plusYears(10))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid retail fixed deposit amount or tenure");
        }
    }
}
