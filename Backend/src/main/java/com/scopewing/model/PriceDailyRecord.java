package com.scopewing.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PriceDailyRecord(
        String symbol,
        LocalDate tradeDate,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        boolean synthetic,
        String sourceName,
        String sourceUrl
) {}
