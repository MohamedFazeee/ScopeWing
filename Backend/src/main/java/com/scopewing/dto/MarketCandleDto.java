package com.scopewing.dto;

import java.math.BigDecimal;

public record MarketCandleDto(
        long time,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        long volume
) {}
