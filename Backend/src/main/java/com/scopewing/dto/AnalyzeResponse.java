package com.scopewing.dto;

import com.scopewing.model.RiskTolerance;

import java.math.BigDecimal;
import java.time.Instant;

public record AnalyzeResponse(
        String reportId,
        Instant generatedAt,
        Integer age,
        RiskTolerance riskTolerance,
        BigDecimal allocationAmount,
        boolean containsSyntheticData,
        IdentityResult identity,
        FundamentalsResult fundamentals,
        MarketActivityResult marketActivity,
        NewsCheckResult news,
        ScoreBreakdown score,
        SummaryResult summary,
        String disclaimer
) {}
