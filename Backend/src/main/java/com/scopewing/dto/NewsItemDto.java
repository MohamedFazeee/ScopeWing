package com.scopewing.dto;

import com.scopewing.model.NewsTag;

import java.time.Instant;

public record NewsItemDto(
        String title,
        String url,
        String sourceName,
        Instant publishedAt,
        NewsTag tag,
        String tagLabel,
        String rationale,
        boolean synthetic,
        String source,
        boolean verified
) {
    public NewsItemDto(String title, String url, String sourceName, Instant publishedAt,
                       NewsTag tag, String tagLabel, String rationale, boolean synthetic) {
        this(title, url, sourceName, publishedAt, tag, tagLabel, rationale, synthetic,
                sourceName, tag == NewsTag.OFFICIAL);
    }
}
