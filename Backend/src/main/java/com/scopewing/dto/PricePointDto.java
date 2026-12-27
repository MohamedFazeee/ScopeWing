package com.scopewing.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PricePointDto(
        LocalDate date,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume,
        Double dailyReturnPct,
        Double returnZScore,
        Double volumeZScore,
        boolean spike
) {}
