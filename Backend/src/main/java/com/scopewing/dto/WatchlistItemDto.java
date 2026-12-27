package com.scopewing.dto;

import java.time.Instant;

public record WatchlistItemDto(String symbol, String companyName, String exchange, Instant addedAt) {}
