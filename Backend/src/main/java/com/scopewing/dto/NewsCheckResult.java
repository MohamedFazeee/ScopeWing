package com.scopewing.dto;

import java.time.Instant;
import java.util.List;

public record NewsCheckResult(
        boolean officialFeedChecked,
        boolean sebiFeedChecked,
        boolean googleNewsChecked,
        String overallStatus,
        List<NewsItemDto> items,
        List<String> sourceNotes,
        Instant checkedAt
) {}
