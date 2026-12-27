package com.scopewing.model;

import java.math.BigDecimal;
import java.time.Instant;

public record FundamentalsRecord(
        String symbol,
        String periodLabel,
        BigDecimal marketCapCr,
        BigDecimal peRatio,
        BigDecimal pbRatio,
        BigDecimal debtToEquity,
        BigDecimal roePct,
        BigDecimal revenueGrowthYoyPct,
        BigDecimal netMarginPct,
        String sourceName,
        String sourceUrl,
        boolean synthetic,
        Instant fetchedAt
) {}
