package com.scopewing.service;

import com.scopewing.config.AppProperties;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.model.AnnouncementRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.model.SpikeClassification;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class AnomalyAnalysisServiceTest {

    private final AnomalyAnalysisService service = new AnomalyAnalysisService(new AppProperties(
            false, 10, 10240, 15, null, null, null, null,
            new AppProperties.Analysis(20, 2.5, 14, 14)
    ));

    @Test
    void handCheckedZScoreAndZeroStdDevGuard() {
        assertEquals(3.0, AnomalyAnalysisService.computeZScore(16.0, 10.0, 2.0), 1e-9);
        assertEquals(-2.5, AnomalyAnalysisService.computeZScore(5.0, 10.0, 2.0), 1e-9);
        assertEquals(0.0, AnomalyAnalysisService.computeZScore(10.0, 10.0, 0.0), 1e-9);
    }

    @Test
    void handCheckedAtr14OnConstantTrueRangeSeries() {
        // Each day has high = prevClose + 2, low = prevClose - 2, close = prevClose => TR = 4.0 every day
        List<PriceDailyRecord> bars = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 11, 1);
        for (int i = 0; i < 15; i++) {
            bars.add(bar("TEST", start.plusDays(i), 100, 102, 98, 100, 10000));
        }
        Double atr = AnomalyAnalysisService.computeAtr(bars, 14);
        assertNotNull(atr);
        assertEquals(4.0, atr, 1e-9);
        assertNull(AnomalyAnalysisService.computeAtr(bars.subList(0, 14), 14));
    }

    @Test
    void handCheckedRsi14EdgeAndBalancedCases() {
        List<PriceDailyRecord> flat = new ArrayList<>();
        List<PriceDailyRecord> rising = new ArrayList<>();
        List<PriceDailyRecord> mixed = new ArrayList<>();
        LocalDate start = LocalDate.of(2026, 11, 1);
        for (int i = 0; i < 15; i++) {
            flat.add(bar("TEST", start.plusDays(i), 100, 100, 100, 100, 1000));
            rising.add(bar("TEST", start.plusDays(i), 100 + i, 101 + i, 99 + i, 100 + i, 1000));
            // Alternating +2 / -1 across 14 steps: 7 gains of 2 (=14), 7 losses of 1 (=7) => RS = 2 => RSI = 66.6667
            double close = 100;
            for (int k = 1; k <= i; k++) {
                close += (k % 2 == 1) ? 2.0 : -1.0;
            }
            mixed.add(bar("TEST", start.plusDays(i), close, close + 1, close - 1, close, 1000));
        }

        assertEquals(50.0, AnomalyAnalysisService.computeRsi(flat, 14), 1e-9);
        assertEquals(100.0, AnomalyAnalysisService.computeRsi(rising, 14), 1e-9);
        assertEquals(66.6666667, AnomalyAnalysisService.computeRsi(mixed, 14), 1e-5);
    }

    @Test
    void spikeClassificationHandlesNewsBackedSuspiciousAndUnchecked() {
        List<PriceDailyRecord> bars = new ArrayList<>();
        LocalDate day = LocalDate.of(2026, 11, 2);
        double close = 100.0;
        for (int i = 0; i < 23; i++) {
            if (i == 22) {
                double next = close * 1.12;
                bars.add(bar("TEST", day, close, next, close, next, 500_000));
                close = next;
            } else {
                double delta = (i % 2 == 0) ? 0.5 : -0.4;
                double next = close + delta;
                bars.add(bar("TEST", day, close, Math.max(close, next) + 0.5, Math.min(close, next) - 0.5, next, 100_000));
                close = next;
            }
            day = day.plusDays(1);
        }
        LocalDate spikeDate = bars.get(22).tradeDate();
        AnnouncementRecord matchingAnn = new AnnouncementRecord(
                "TEST",
                spikeDate.atStartOfDay().plusSeconds(3600).toInstant(java.time.ZoneOffset.UTC),
                "Official Filing",
                "https://www.bseindia.com/",
                "BSE",
                true
        );

        MarketActivityResult newsBacked = service.analyze(bars, List.of(matchingAnn), true, "Checked", Instant.now());
        assertEquals(1, newsBacked.spikes().size());
        assertEquals(SpikeClassification.EXPECTED_NEWS_BACKED, newsBacked.spikes().get(0).classification());

        MarketActivityResult suspicious = service.analyze(bars, List.of(), true, "Checked", Instant.now());
        assertEquals(1, suspicious.spikes().size());
        assertEquals(SpikeClassification.SUSPICIOUS_NO_ANNOUNCEMENT, suspicious.spikes().get(0).classification());

        MarketActivityResult unchecked = service.analyze(bars, List.of(), false, "Unchecked", Instant.now());
        assertEquals(1, unchecked.spikes().size());
        assertEquals(SpikeClassification.UNCHECKED, unchecked.spikes().get(0).classification());
    }

    private static PriceDailyRecord bar(String symbol, LocalDate date, double o, double h, double l, double c, long vol) {
        return new PriceDailyRecord(
                symbol, date,
                BigDecimal.valueOf(o), BigDecimal.valueOf(h), BigDecimal.valueOf(l), BigDecimal.valueOf(c),
                vol, true, "SYNTHETIC_TEST_DATA", null
        );
    }
}
