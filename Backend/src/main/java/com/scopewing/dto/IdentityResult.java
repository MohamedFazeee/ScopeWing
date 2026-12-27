package com.scopewing.dto;

import com.scopewing.model.VerificationStatus;

import java.time.Instant;

public record IdentityResult(
        VerificationStatus status,
        String statusLabel,
        String query,
        String matchedSymbol,
        String matchedName,
        String matchedCin,
        String exchange,
        Double similarityScore,
        String lookalikeWarning,
        boolean dataUnavailable,
        boolean synthetic,
        String sourceName,
        String sourceUrl,
        Instant checkedAt
) {}
