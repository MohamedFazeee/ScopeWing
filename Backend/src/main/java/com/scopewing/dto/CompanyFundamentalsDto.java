package com.scopewing.dto;

import java.math.BigDecimal;

public record CompanyFundamentalsDto(
        BigDecimal marketCap,
        BigDecimal peRatio,
        BigDecimal pbRatio,
        BigDecimal roePct,
        BigDecimal debtToEquity
) {}
