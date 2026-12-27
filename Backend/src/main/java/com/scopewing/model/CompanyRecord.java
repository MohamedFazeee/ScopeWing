package com.scopewing.model;

import java.time.Instant;

public record CompanyRecord(
        String symbol,
        String cin,
        String name,
        String exchange,
        String status,
        boolean synthetic,
        String sourceName,
        String sourceUrl,
        Instant updatedAt
) {}
