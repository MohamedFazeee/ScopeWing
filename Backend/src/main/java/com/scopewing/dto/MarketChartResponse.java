package com.scopewing.dto;

import java.math.BigDecimal;
import java.util.List;

public record MarketChartResponse(
        String symbol,
        String timeframe,
        String interval,
        BigDecimal latestPrice,
        BigDecimal previousClose,
        BigDecimal changePct,
        List<MarketCandleDto> candles
) {}
