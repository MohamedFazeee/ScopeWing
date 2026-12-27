package com.scopewing.dto;

import java.util.List;

public record NewsFeedResponse(
        String category,
        boolean checked,
        List<String> sourceNotes,
        List<NewsFeedItemDto> items
) {}
