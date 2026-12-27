package com.scopewing.dto;

import java.time.Instant;
import java.util.List;

public record MarketActivityResult(
        boolean available,
        int sessionCount,
        Double latestClose,
        Double atr14,
        Double atrPctOfClose,
        Double rsi14,
        List<PricePointDto> priceSeries,
        List<SpikeEventDto> spikes,
        String announcementFeedStatus,
        String note,
        boolean synthetic,
        String sourceName,
        String sourceUrl,
        Instant checkedAt
) {}
