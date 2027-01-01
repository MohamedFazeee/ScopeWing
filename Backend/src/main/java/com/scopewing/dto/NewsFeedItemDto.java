package com.scopewing.dto;

import java.time.Instant;

public record NewsFeedItemDto(
        String title,
        String url,
        String sourceName,
        Instant publishedAt,
        String tag,
        String factCheckNote,
        String source,
        boolean verified
) {
    public NewsFeedItemDto(String title, String url, String sourceName, Instant publishedAt,
                           String tag, String factCheckNote) {
        this(title, url, sourceName, publishedAt, tag, factCheckNote, sourceName, "OFFICIAL".equals(tag));
    }
}
