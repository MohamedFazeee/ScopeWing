package com.scopewing.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record MarketQuoteCacheRecord(
        String symbol,
        BigDecimal latestPrice,
        BigDecimal previousClose,
        long latestVolume,
        LocalDate latestTradeDate,
        String sourceUrl,
        Instant fetchedAt
) {}
