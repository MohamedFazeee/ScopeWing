package com.scopewing.model;

import java.time.Instant;

public record AnnouncementRecord(
        String symbol,
        Instant publishedAt,
        String title,
        String url,
        String sourceName,
        boolean synthetic
) {}
