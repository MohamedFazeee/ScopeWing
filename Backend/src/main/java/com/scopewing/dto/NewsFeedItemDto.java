package com.scopewing.dto;

import java.time.Instant;

public record NewsFeedItemDto(
        String title,
        String url,
        String sourceName,
        Instant publishedAt,
        String tag,
        String factCheckNote
) {}
