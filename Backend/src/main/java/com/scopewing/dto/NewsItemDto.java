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
        boolean synthetic
) {}
