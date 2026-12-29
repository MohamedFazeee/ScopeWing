package com.scopewing.dto;

import java.math.BigDecimal;
import java.util.List;

public record PersonalisedCheckResponse(
        String symbol,
        String companyName,
        BigDecimal livePrice,
        long liveVolume,
        BigDecimal marketCapCr,
        BigDecimal peRatio,
        String fundamentalsSource,
        Integer overallScore,
        String matchLabel,
        List<Factor> factors
) {
    public record Factor(
            String name,
            String status,
            String userPreference,
            String stockValue,
            String reason
    ) {}
}
