package com.scopewing.dto;

import com.scopewing.model.SpikeClassification;

import java.time.LocalDate;

public record SpikeEventDto(
        LocalDate tradeDate,
        double dailyReturnPct,
        long volume,
        double returnZScore,
        double volumeZScore,
        SpikeClassification classification,
        String classificationLabel,
        String matchedAnnouncementTitle,
        String matchedAnnouncementUrl,
        String matchedAnnouncementDate,
        String rationale
) {}
