package com.scopewing.dto;

import java.time.Instant;

public record EvidenceEntry(
        String pillar,
        String ruleId,
        String finding,
        int pointsDeducted,
        String sourceName,
        String sourceUrl,
        Instant timestamp
) {}
