package com.scopewing.service;

import com.scopewing.dto.EvidenceEntry;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.NewsItemDto;
import com.scopewing.dto.ScoreBreakdown;
import com.scopewing.dto.SpikeEventDto;
import com.scopewing.model.NewsTag;
import com.scopewing.model.RiskTolerance;
import com.scopewing.model.SpikeClassification;
import com.scopewing.model.VerificationStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic suitability scoring engine (0-100, educational risk guidance only).
 * Every deduction produces an EvidenceEntry with rule ID, source, URL, and timestamp.
 * Never claims SEBI alignment without citing a rule; withholds score on Lookalike Alerts.
 */
@Service
public class SuitabilityScoringService {

    public static final int MAX_FUNDAMENTALS_DEDUCTION = 30;
    public static final int MAX_MARKET_DEDUCTION = 35;
    public static final int MAX_PROMOTION_DEDUCTION = 25;
    public static final int MAX_PROFILE_DEDUCTION = 10;

    public ScoreBreakdown score(
            IdentityResult identity,
            FundamentalsResult fundamentals,
            MarketActivityResult marketActivity,
            NewsCheckResult news,
            Integer age,
            RiskTolerance risk,
            Instant now
    ) {
        if (identity.status() == VerificationStatus.LOOKALIKE_ALERT) {
            return new ScoreBreakdown(
                    null,
                    false,
                    true,
                    0, 0, 0, 0,
                    "Score unavailable",
                    String.format(Locale.ROOT,
                            "We couldn't calculate a score because the symbol didn't match exactly. Please select %s from the search list.",
                            identity.matchedName()),
                    List.of(new EvidenceEntry(
                            "Identity",
                            "ID-LOOKALIKE",
                            identity.lookalikeWarning(),
                            0,
                            identity.sourceName(),
                            identity.sourceUrl(),
                            now
                    ))
            );
        }

        if (identity.status() == VerificationStatus.NOT_FOUND) {
            String note = identity.dataUnavailable()
                    ? "Score cannot be calculated because company master data is unavailable."
                    : "Score cannot be calculated because no matching company was found in the loaded master dataset.";
            return new ScoreBreakdown(
                    null,
                    true,
                    false,
                    0, 0, 0, 0,
                    "Unavailable",
                    note,
                    List.of(new EvidenceEntry(
                            "Identity",
                            identity.dataUnavailable() ? "ID-DATA-MISSING" : "ID-NOT-FOUND",
                            note,
                            0,
                            identity.sourceName(),
                            identity.sourceUrl(),
                            now
                    ))
            );
        }

        List<EvidenceEntry> evidence = new ArrayList<>();
        boolean partial = false;

        // 1. Fundamentals pillar (up to 30 deducted)
        int fundDeducted = 0;
        if (fundamentals == null || !fundamentals.available()) {
            partial = true;
            evidence.add(new EvidenceEntry(
                    "Fundamentals",
                    "FUND-MISSING",
                    "Fundamentals data is not available, so this part of the check is incomplete.",
                    0,
                    "Not available",
                    null,
                    now
            ));
        } else {
            if (fundamentals.debtToEquity() != null) {
                double de = fundamentals.debtToEquity().doubleValue();
                if (de > 2.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-DE-HIGH",
                            String.format(Locale.ROOT, "High Debt: This company relies heavily on borrowed money (Debt-to-Equity: %.2f).", de),
                            10, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                } else if (de > 1.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-DE-MOD",
                            String.format(Locale.ROOT, "Debt is elevated: Borrowed money is a notable part of the company's funding (Debt-to-Equity: %.2f).", de),
                            5, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                }
            } else {
                partial = true;
            }

            if (fundamentals.netMarginPct() != null) {
                double nm = fundamentals.netMarginPct().doubleValue();
                if (nm < 0.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-NM-NEG",
                            String.format(Locale.ROOT, "Net profit margin is %.2f%% (< 0%%), showing net loss in the latest period (%s).", nm, fundamentals.periodLabel()),
                            10, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                } else if (nm < 5.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-NM-LOW",
                            String.format(Locale.ROOT, "Net profit margin is %.2f%% (< 5%%), leaving limited buffer against cost shocks.", nm),
                            5, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                }
            } else {
                partial = true;
            }

            if (fundamentals.revenueGrowthYoyPct() != null) {
                double rg = fundamentals.revenueGrowthYoyPct().doubleValue();
                if (rg < -10.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-REV-DROP",
                            String.format(Locale.ROOT, "YoY revenue growth is %.2f%% (< -10%%).", rg),
                            6, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                } else if (rg < 0.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-REV-NEG",
                            String.format(Locale.ROOT, "YoY revenue growth is %.2f%% (< 0%%).", rg),
                            3, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                }
            } else {
                partial = true;
            }

            if (fundamentals.roePct() != null) {
                double roe = fundamentals.roePct().doubleValue();
                if (roe < 5.0) {
                    fundDeducted += addEvidence(evidence, "Fundamentals", "FUND-ROE-LOW",
                            String.format(Locale.ROOT, "Return on Equity (ROE) is %.2f%% (< 5%%).", roe),
                            4, fundamentals.sourceName(), fundamentals.sourceUrl(), now);
                }
            } else {
                partial = true;
            }
            fundDeducted = Math.min(fundDeducted, MAX_FUNDAMENTALS_DEDUCTION);
        }

        // 2. Market Activity pillar (up to 35 deducted)
        int marketDeducted = 0;
        int suspiciousSpikes = 0;
        boolean highVolatility = false;

        if (marketActivity == null || !marketActivity.available() || marketActivity.sessionCount() < 22) {
            partial = true;
            evidence.add(new EvidenceEntry(
                    "Market Activity",
                    "MKT-DATA-LIMITED",
                    "Limited Price History: Fewer than 22 trading days of data are available, so price-spike checks are partial.",
                    0,
                    marketActivity != null ? marketActivity.sourceName() : "Not available",
                    marketActivity != null ? marketActivity.sourceUrl() : null,
                    now
            ));
        } else {
            int spikePenalty = 0;
            for (SpikeEventDto spike : marketActivity.spikes()) {
                if (spike.classification() == SpikeClassification.SUSPICIOUS_NO_ANNOUNCEMENT) {
                    suspiciousSpikes++;
                    int pts = Math.min(10, Math.max(0, 25 - spikePenalty));
                    if (pts > 0) {
                        spikePenalty += addEvidence(evidence, "Market Activity", "MKT-SPIKE-SUSPICIOUS",
                                String.format(Locale.ROOT,
                                        "Spike on %s (return %.2f%%, return Z=%.2f, volume Z=%.2f) had no official announcement within 1 trading day.",
                                        spike.tradeDate(), spike.dailyReturnPct(), spike.returnZScore(), spike.volumeZScore()),
                                pts, marketActivity.sourceName(), marketActivity.sourceUrl(), now);
                    }
                } else if (spike.classification() == SpikeClassification.EXPECTED_NEWS_BACKED) {
                    evidence.add(new EvidenceEntry(
                            "Market Activity",
                            "MKT-SPIKE-NEWS-BACKED",
                            String.format(Locale.ROOT,
                                    "Spike on %s matched official announcement \"%s\" (0 points deducted).",
                                    spike.tradeDate(), spike.matchedAnnouncementTitle()),
                            0,
                            marketActivity.sourceName(),
                            spike.matchedAnnouncementUrl(),
                            now
                    ));
                } else {
                    partial = true;
                    evidence.add(new EvidenceEntry(
                            "Market Activity",
                            "MKT-SPIKE-UNCHECKED",
                            String.format(Locale.ROOT,
                                    "Spike on %s could not be cross-checked because official announcement feed was unavailable (Unchecked).",
                                    spike.tradeDate()),
                            0,
                            "Unchecked",
                            null,
                            now
                    ));
                }
            }
            marketDeducted += spikePenalty;

            if (marketActivity.rsi14() != null && (marketActivity.rsi14() > 75.0 || marketActivity.rsi14() < 25.0)) {
                marketDeducted += addEvidence(evidence, "Market Activity", "MKT-RSI-EXTREME",
                        String.format(Locale.ROOT, "RSI(14) is %.2f (outside 25-75 neutral range), signalling stretched momentum.", marketActivity.rsi14()),
                        5, marketActivity.sourceName(), marketActivity.sourceUrl(), now);
            }

            if (marketActivity.atrPctOfClose() != null && marketActivity.atrPctOfClose() > 5.0) {
                highVolatility = true;
                marketDeducted += addEvidence(evidence, "Market Activity", "MKT-ATR-HIGH",
                        String.format(Locale.ROOT, "ATR(14) is %.2f%% of latest close (> 5%%), indicating elevated daily price swings.", marketActivity.atrPctOfClose()),
                        5, marketActivity.sourceName(), marketActivity.sourceUrl(), now);
            } else if (marketActivity.atrPctOfClose() != null && marketActivity.atrPctOfClose() > 4.0) {
                highVolatility = true;
            }
            marketDeducted = Math.min(marketDeducted, MAX_MARKET_DEDUCTION);
        }

        // 3. Promotion Risk pillar (up to 25 deducted)
        int promoDeducted = 0;
        if (news == null || (!news.sebiFeedChecked() && !news.googleNewsChecked() && !news.officialFeedChecked())) {
            partial = true;
            evidence.add(new EvidenceEntry(
                    "Promotion Risk",
                    "PROMO-UNCHECKED",
                    "News and regulatory feeds were unavailable, so this part of the check is incomplete.",
                    0,
                    "Unchecked",
                    null,
                    now
            ));
        } else {
            if (!news.googleNewsChecked() || !news.sebiFeedChecked()) {
                partial = true;
            }
            long hypeCount = news.items().stream().filter(i -> i.tag() == NewsTag.PROMOTIONAL_HYPE).count();
            long unverifiedCount = news.items().stream().filter(i -> i.tag() == NewsTag.UNVERIFIED).count();

            int hypePenalty = 0;
            for (NewsItemDto item : news.items()) {
                if (item.tag() == NewsTag.PROMOTIONAL_HYPE && hypePenalty < 20) {
                    int pts = Math.min(8, 20 - hypePenalty);
                    hypePenalty += addEvidence(evidence, "Promotion Risk", "PROMO-HYPE-ITEM",
                            "Headline flagged with promotional hype signal wording: \"" + item.title() + "\".",
                            pts, item.sourceName(), item.url(), now);
                }
            }
            promoDeducted += hypePenalty;

            if (unverifiedCount >= 3) {
                promoDeducted += addEvidence(evidence, "Promotion Risk", "PROMO-UNVERIFIED-VOLUME",
                        String.format(Locale.ROOT,
                                "Unverified News: Found %d news mentions that aren't backed by official exchange filings yet.",
                                unverifiedCount),
                        5, "Google News RSS", null, now);
            } else if (hypeCount == 0 && unverifiedCount == 0) {
                evidence.add(new EvidenceEntry(
                        "Promotion Risk",
                        "PROMO-CLEAR",
                        "No promotional hype wording detected across checked sources.",
                        0,
                        news.overallStatus(),
                        null,
                        now
                ));
            }
            promoDeducted = Math.min(promoDeducted, MAX_PROMOTION_DEDUCTION);
        }

        // 4. Profile Mismatch pillar (up to 10 deducted)
        int profileDeducted = 0;
        if (risk == RiskTolerance.CONSERVATIVE && (highVolatility || suspiciousSpikes > 0)) {
            profileDeducted += addEvidence(evidence, "Profile Mismatch", "PROF-CONS-VOLATILE",
                    "Conservative risk profile conflicts with elevated price volatility or unannounced spikes.",
                    6, "Investor Profile Input", null, now);
        }
        if (age != null && age >= 60 && risk == RiskTolerance.AGGRESSIVE) {
            profileDeducted += addEvidence(evidence, "Profile Mismatch", "PROF-AGE-AGGR",
                    "Age >= 60 paired with Aggressive tolerance warrants extra attention to preserving invested funds.",
                    4, "Investor Profile Input", null, now);
        }
        profileDeducted = Math.min(profileDeducted, MAX_PROFILE_DEDUCTION);

        int total = Math.max(0, 100 - (fundDeducted + marketDeducted + promoDeducted + profileDeducted));
        String bandLabel = total >= 75 ? "Lower Observed Risk Signals"
                : total >= 50 ? "Moderate Risk Signals"
                : "Elevated Risk Signals";
        if (partial) {
            bandLabel = bandLabel + " (Partial)";
        }

        String note = partial
                ? "Partial score: one or more sections were incomplete or unchecked. Missing data is not treated as clean or unsafe."
                : "All sections were checked using consistent rules. Educational risk guidance only — not investment advice.";

        return new ScoreBreakdown(
                total,
                partial,
                false,
                fundDeducted,
                marketDeducted,
                promoDeducted,
                profileDeducted,
                bandLabel,
                note,
                evidence
        );
    }

    private static int addEvidence(
            List<EvidenceEntry> evidence,
            String pillar,
            String ruleId,
            String finding,
            int points,
            String sourceName,
            String sourceUrl,
            Instant timestamp
    ) {
        evidence.add(new EvidenceEntry(pillar, ruleId, finding, points, sourceName, sourceUrl, timestamp));
        return points;
    }
}
