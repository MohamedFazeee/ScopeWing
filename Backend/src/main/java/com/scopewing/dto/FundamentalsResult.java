package com.scopewing.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record FundamentalsResult(
        boolean available,
        String periodLabel,
        BigDecimal marketCapCr,
        BigDecimal peRatio,
        BigDecimal pbRatio,
        BigDecimal debtToEquity,
        BigDecimal roePct,
        BigDecimal revenueGrowthYoyPct,
        BigDecimal netMarginPct,
        String note,
        boolean synthetic,
        String sourceName,
        String sourceUrl,
        Instant fetchedAt
) {
    public static FundamentalsResult unavailable(String note) {
        return new FundamentalsResult(
                false, "Not available", null, null, null, null, null, null, null,
                note, false, "Not available", null, Instant.now()
        );
    }
}
