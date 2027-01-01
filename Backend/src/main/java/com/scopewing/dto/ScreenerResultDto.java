package com.scopewing.dto;

import java.math.BigDecimal;

public record ScreenerResultDto(
        String symbol,
        String companyName,
        String sector,
        BigDecimal latestPrice,
        BigDecimal marketCapCr,
        BigDecimal peRatio,
        BigDecimal pbRatio,
        BigDecimal roe,
        BigDecimal roce,
        BigDecimal debtToEquity,
        BigDecimal dividendYield,
        BigDecimal promoterHolding,
        BigDecimal promoterPledging,
        BigDecimal profitGrowth3y,
        BigDecimal salesGrowth3y
) {}
