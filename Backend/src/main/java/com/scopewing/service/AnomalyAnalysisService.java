package com.scopewing.service;

import com.scopewing.config.AppProperties;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.PricePointDto;
import com.scopewing.dto.SpikeEventDto;
import com.scopewing.model.AnnouncementRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.model.SpikeClassification;
import org.apache.commons.math3.stat.descriptive.DescriptiveStatistics;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic technical anomaly detector:
 * - Z-score of daily return and volume against the previous 20 sessions (Commons Math)
 * - ATR(14) using Wilder's smoothing
 * - RSI(14) using Wilder's smoothing
 * - Spike classification against official announcements within +/- 1 trading day
 */
@Service
public class AnomalyAnalysisService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final int zWindow;
    private final double zThreshold;
    private final int atrPeriod;
    private final int rsiPeriod;

    public AnomalyAnalysisService(AppProperties properties) {
        AppProperties.Analysis cfg = properties.analysis();
        this.zWindow = cfg != null ? cfg.zScoreWindow() : 20;
        this.zThreshold = cfg != null ? cfg.zScoreThreshold() : 2.5;
        this.atrPeriod = cfg != null ? cfg.atrPeriod() : 14;
        this.rsiPeriod = cfg != null ? cfg.rsiPeriod() : 14;
    }

    public MarketActivityResult analyze(
            List<PriceDailyRecord> prices,
            List<AnnouncementRecord> officialAnnouncements,
            boolean announcementFeedChecked,
            String announcementFeedStatus,
            Instant checkedAt
    ) {
        if (prices == null || prices.isEmpty()) {
            return new MarketActivityResult(
                    false, 0, null, null, null, null,
                    List.of(), List.of(),
                    announcementFeedChecked ? announcementFeedStatus : "Unchecked",
                    "Daily price history is not available for this symbol.",
                    false, "Price History DB", null, checkedAt
            );
        }

        int n = prices.size();
        double[] returns = new double[n];
        for (int i = 1; i < n; i++) {
            double prevClose = prices.get(i - 1).close().doubleValue();
            double close = prices.get(i).close().doubleValue();
            returns[i] = prevClose > 0.0 ? (close - prevClose) / prevClose : 0.0;
        }

        List<PricePointDto> points = new ArrayList<>(n);
        List<SpikeEventDto> spikes = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            PriceDailyRecord bar = prices.get(i);
            Double dailyReturnPct = i > 0 ? round(returns[i] * 100.0, 2) : null;
            Double retZ = null;
            Double volZ = null;
            boolean isSpike = false;

            // Need strictly `zWindow` previous sessions with defined returns (so i >= zWindow + 1)
            if (i >= zWindow + 1) {
                DescriptiveStatistics retStats = new DescriptiveStatistics();
                DescriptiveStatistics volStats = new DescriptiveStatistics();
                for (int j = i - zWindow; j < i; j++) {
                    retStats.addValue(returns[j]);
                    volStats.addValue(prices.get(j).volume());
                }
                retZ = round(computeZScore(returns[i], retStats.getMean(), retStats.getStandardDeviation()), 2);
                volZ = round(computeZScore(bar.volume(), volStats.getMean(), volStats.getStandardDeviation()), 2);
                isSpike = Math.abs(retZ) >= zThreshold || volZ >= zThreshold;

                if (isSpike) {
                    spikes.add(classifySpike(prices, i, dailyReturnPct, retZ, volZ, officialAnnouncements, announcementFeedChecked));
                }
            }

            points.add(new PricePointDto(
                    bar.tradeDate(),
                    bar.open(),
                    bar.high(),
                    bar.low(),
                    bar.close(),
                    bar.volume(),
                    dailyReturnPct,
                    retZ,
                    volZ,
                    isSpike
            ));
        }

        double latestClose = prices.get(n - 1).close().doubleValue();
        Double atr = computeAtr(prices, atrPeriod);
        Double atrPct = (atr != null && latestClose > 0.0) ? round((atr / latestClose) * 100.0, 2) : null;
        Double rsi = computeRsi(prices, rsiPeriod);

        boolean synthetic = prices.stream().anyMatch(PriceDailyRecord::synthetic);
        String sourceName = prices.get(n - 1).sourceName();
        String sourceUrl = prices.get(n - 1).sourceUrl();
        String note = n < zWindow + 2
                ? String.format(Locale.ROOT, "Only %d sessions available; at least %d sessions are needed for 20-session Z-score spikes.", n, zWindow + 2)
                : String.format(Locale.ROOT, "Analyzed %d daily sessions using %d-session rolling Z-score (threshold %.1f), ATR(%d), and RSI(%d).", n, zWindow, zThreshold, atrPeriod, rsiPeriod);

        return new MarketActivityResult(
                true,
                n,
                round(latestClose, 2),
                atr != null ? round(atr, 2) : null,
                atrPct,
                rsi != null ? round(rsi, 2) : null,
                points,
                spikes,
                announcementFeedChecked ? announcementFeedStatus : "Unchecked",
                note,
                synthetic,
                sourceName,
                sourceUrl,
                checkedAt
        );
    }

    private SpikeEventDto classifySpike(
            List<PriceDailyRecord> prices,
            int index,
            double dailyReturnPct,
            double retZ,
            double volZ,
            List<AnnouncementRecord> officialAnnouncements,
            boolean announcementFeedChecked
    ) {
        LocalDate spikeDate = prices.get(index).tradeDate();
        long volume = prices.get(index).volume();

        if (!announcementFeedChecked) {
            return new SpikeEventDto(
                    spikeDate, dailyReturnPct, volume, retZ, volZ,
                    SpikeClassification.UNCHECKED,
                    SpikeClassification.UNCHECKED.getLabel(),
                    null, null, null,
                    "Official announcement feed was unavailable when checking +/- 1 trading day around this spike."
            );
        }

        LocalDate prevTradingDate = index > 0 ? prices.get(index - 1).tradeDate() : previousWeekday(spikeDate);
        LocalDate nextTradingDate = index + 1 < prices.size() ? prices.get(index + 1).tradeDate() : nextWeekday(spikeDate);

        if (officialAnnouncements != null) {
            for (AnnouncementRecord a : officialAnnouncements) {
                LocalDate annDate = a.publishedAt().atZone(IST).toLocalDate();
                if (!annDate.isBefore(prevTradingDate) && !annDate.isAfter(nextTradingDate)) {
                    return new SpikeEventDto(
                            spikeDate, dailyReturnPct, volume, retZ, volZ,
                            SpikeClassification.EXPECTED_NEWS_BACKED,
                            SpikeClassification.EXPECTED_NEWS_BACKED.getLabel(),
                            a.title(),
                            a.url(),
                            annDate.toString(),
                            String.format(Locale.ROOT, "Official announcement dated %s falls within 1 trading day (%s to %s).",
                                    annDate, prevTradingDate, nextTradingDate)
                    );
                }
            }
        }

        return new SpikeEventDto(
                spikeDate, dailyReturnPct, volume, retZ, volZ,
                SpikeClassification.SUSPICIOUS_NO_ANNOUNCEMENT,
                SpikeClassification.SUSPICIOUS_NO_ANNOUNCEMENT.getLabel(),
                null, null, null,
                String.format(Locale.ROOT, "No official announcement found within 1 trading day (%s to %s). Treat as a signal to verify, not proof of wrongdoing.",
                        prevTradingDate, nextTradingDate)
        );
    }

    /**
     * Computes Z-score; returns 0.0 when standard deviation is zero or non-finite.
     */
    public static double computeZScore(double value, double mean, double stdDev) {
        if (!Double.isFinite(stdDev) || stdDev <= 1e-12) {
            return 0.0;
        }
        return (value - mean) / stdDev;
    }

    /**
     * Wilder's Average True Range ATR(period). Requires at least period + 1 sessions.
     */
    public static Double computeAtr(List<PriceDailyRecord> prices, int period) {
        if (prices == null || prices.size() < period + 1 || period <= 0) {
            return null;
        }
        double[] tr = new double[prices.size()];
        for (int i = 1; i < prices.size(); i++) {
            double high = prices.get(i).high().doubleValue();
            double low = prices.get(i).low().doubleValue();
            double prevClose = prices.get(i - 1).close().doubleValue();
            tr[i] = Math.max(high - low, Math.max(Math.abs(high - prevClose), Math.abs(low - prevClose)));
        }
        double sum = 0.0;
        for (int i = 1; i <= period; i++) {
            sum += tr[i];
        }
        double atr = sum / period;
        for (int i = period + 1; i < prices.size(); i++) {
            atr = ((atr * (period - 1)) + tr[i]) / period;
        }
        return atr;
    }

    /**
     * Wilder's Relative Strength Index RSI(period). Requires at least period + 1 sessions.
     */
    public static Double computeRsi(List<PriceDailyRecord> prices, int period) {
        if (prices == null || prices.size() < period + 1 || period <= 0) {
            return null;
        }
        double gainSum = 0.0;
        double lossSum = 0.0;
        for (int i = 1; i <= period; i++) {
            double delta = prices.get(i).close().doubleValue() - prices.get(i - 1).close().doubleValue();
            if (delta > 0) {
                gainSum += delta;
            } else {
                lossSum += -delta;
            }
        }
        double avgGain = gainSum / period;
        double avgLoss = lossSum / period;
        for (int i = period + 1; i < prices.size(); i++) {
            double delta = prices.get(i).close().doubleValue() - prices.get(i - 1).close().doubleValue();
            double gain = Math.max(delta, 0.0);
            double loss = Math.max(-delta, 0.0);
            avgGain = ((avgGain * (period - 1)) + gain) / period;
            avgLoss = ((avgLoss * (period - 1)) + loss) / period;
        }
        if (avgLoss <= 1e-12 && avgGain <= 1e-12) {
            return 50.0;
        }
        if (avgLoss <= 1e-12) {
            return 100.0;
        }
        double rs = avgGain / avgLoss;
        return 100.0 - (100.0 / (1.0 + rs));
    }

    private static LocalDate previousWeekday(LocalDate date) {
        LocalDate d = date.minusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.minusDays(1);
        }
        return d;
    }

    private static LocalDate nextWeekday(LocalDate date) {
        LocalDate d = date.plusDays(1);
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    private static double round(double value, int decimals) {
        double scale = Math.pow(10, decimals);
        return Math.round(value * scale) / scale;
    }
}
