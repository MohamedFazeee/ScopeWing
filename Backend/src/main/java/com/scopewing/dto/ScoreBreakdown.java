package com.scopewing.dto;

import java.util.List;

public record ScoreBreakdown(
        Integer totalScore,
        boolean partial,
        boolean withheldForLookalike,
        int fundamentalsDeducted,
        int marketActivityDeducted,
        int promotionRiskDeducted,
        int profileMismatchDeducted,
        String bandLabel,
        String note,
        List<EvidenceEntry> evidence
) {}
