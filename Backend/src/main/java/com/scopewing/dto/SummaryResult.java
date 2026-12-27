package com.scopewing.dto;

import java.time.Instant;

public record SummaryResult(
        String text,
        String generator,
        boolean fallbackUsed,
        String fallbackReason,
        Instant generatedAt
) {}
