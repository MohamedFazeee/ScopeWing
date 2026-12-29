package com.scopewing.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record CompanyFundamentalsDto(
        BigDecimal marketCapCr,
        BigDecimal peRatio,
        BigDecimal pbRatio,
        BigDecimal roePct,
        BigDecimal debtToEquity,
        String sourceName,
        String sourceUrl,
        String periodLabel,
        Instant fetchedAt,
        boolean available
) {}
