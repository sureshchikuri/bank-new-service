package com.bank.deposit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Bank-supplied rate schedule; no default or customer-supplied rates. */
public record FixedDepositRateCard(String version, LocalDate effectiveFrom,
        LocalDate effectiveUntilExclusive, List<Band> bands) {
    public record Band(long minimumDays, long maximumDays, BigDecimal annualRate) {
        public Band {
            Objects.requireNonNull(annualRate);
            if (minimumDays < 7 || maximumDays < minimumDays
                    || annualRate.signum() < 0 || annualRate.compareTo(BigDecimal.valueOf(100)) > 0)
                throw new IllegalArgumentException("Invalid rate band");
        }
    }

    public FixedDepositRateCard {
        if (version == null || version.isBlank() || effectiveFrom == null
                || effectiveUntilExclusive == null || !effectiveUntilExclusive.isAfter(effectiveFrom))
            throw new IllegalArgumentException("Invalid rate card validity");
        bands = List.copyOf(bands);
        if (bands.isEmpty()) throw new IllegalArgumentException("Empty rate card");
        for (int i = 0; i < bands.size(); i++)
            for (int j = i + 1; j < bands.size(); j++)
                if (bands.get(i).minimumDays() <= bands.get(j).maximumDays()
                        && bands.get(j).minimumDays() <= bands.get(i).maximumDays())
                    throw new IllegalArgumentException("Overlapping rate bands");
    }

    public BigDecimal rateFor(BigDecimal principal, LocalDate opening, LocalDate maturity) {
        FixedDepositPolicy.validate(principal, opening, maturity);
        if (opening.isBefore(effectiveFrom) || !opening.isBefore(effectiveUntilExclusive))
            throw new IllegalStateException("No effective rate card");
        long days = java.time.temporal.ChronoUnit.DAYS.between(opening, maturity);
        return bands.stream().filter(b -> days >= b.minimumDays() && days <= b.maximumDays())
                .findFirst().orElseThrow(() -> new IllegalStateException("No applicable rate band")).annualRate();
    }
}
