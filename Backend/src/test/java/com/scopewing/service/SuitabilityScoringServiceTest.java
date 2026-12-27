package com.scopewing.service;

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
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SuitabilityScoringServiceTest {

    private final SuitabilityScoringService service = new SuitabilityScoringService();
    private final Instant now = Instant.parse("2026-12-25T00:00:00Z");

    @Test
    void lookalikeAlertWithholdsScore() {
        IdentityResult lookalike = new IdentityResult(
                VerificationStatus.LOOKALIKE_ALERT, "Lookalike Alert", "SynthAlpa",
                "SYNTHALPHA", "SynthAlpha Demo Industries", "L99999XX2020SYN000001", "NSE",
                0.94, "Lookalike warning", false, true, "SYNTHETIC_TEST_DATA", null, now
        );
        ScoreBreakdown breakdown = service.score(
                lookalike, FundamentalsResult.unavailable("Missing"), null, null,
                30, RiskTolerance.MODERATE, now
        );
        assertNull(breakdown.totalScore());
        assertTrue(breakdown.withheldForLookalike());
        assertFalse(breakdown.evidence().isEmpty());
    }

    @Test
    void missingFundamentalsMarksScorePartialAndLogsEvidence() {
        IdentityResult verified = new IdentityResult(
                VerificationStatus.VERIFIED_LISTED, "Verified Listed", "SYNTHNOFUND",
                "SYNTHNOFUND", "SynthNoFund Demo Corp", "L99999XX2022SYN000004", "NSE",
                1.0, null, false, true, "SYNTHETIC_TEST_DATA", null, now
        );
        MarketActivityResult market = new MarketActivityResult(
                true, 30, 240.0, 3.0, 1.25, 52.0, List.of(), List.of(),
                "Checked", "OK", true, "SYNTHETIC_TEST_DATA", null, now
        );
        NewsCheckResult news = new NewsCheckResult(true, true, true, "All sources checked", List.of(), List.of(), now);

        ScoreBreakdown breakdown = service.score(
                verified, FundamentalsResult.unavailable("Missing"), market, news,
                30, RiskTolerance.MODERATE, now
        );
        assertEquals(100, breakdown.totalScore());
        assertTrue(breakdown.partial());
        assertTrue(breakdown.evidence().stream().anyMatch(e -> "FUND-MISSING".equals(e.ruleId())));
    }

    @Test
    void unsetInvestorProfileUsesNeutralProfileMismatchScore() {
        IdentityResult verified = new IdentityResult(
                VerificationStatus.VERIFIED_LISTED, "Verified Listed", "SYNTHNOFUND",
                "SYNTHNOFUND", "SynthNoFund Demo Corp", "L99999XX2022SYN000004", "NSE",
                1.0, null, false, true, "SYNTHETIC_TEST_DATA", null, now
        );
        MarketActivityResult market = new MarketActivityResult(
                true, 30, 240.0, 6.0, 6.0, 52.0, List.of(), List.of(),
                "Checked", "OK", true, "SYNTHETIC_TEST_DATA", null, now
        );
        NewsCheckResult news = new NewsCheckResult(true, true, true, "All sources checked", List.of(), List.of(), now);

        ScoreBreakdown breakdown = service.score(
                verified, FundamentalsResult.unavailable("Missing"), market, news,
                null, null, now
        );

        assertEquals(0, breakdown.profileMismatchDeducted());
        assertEquals(95, breakdown.totalScore());
    }

    @Test
    void deductionsMatchEvidenceAndRespectCaps() {
        IdentityResult verified = new IdentityResult(
                VerificationStatus.VERIFIED_LISTED, "Verified Listed", "SYNTHBETA",
                "SYNTHBETA", "SynthBeta Demo Motors", "L99999XX2021SYN000002", "BSE",
                1.0, null, false, true, "SYNTHETIC_TEST_DATA", null, now
        );
        FundamentalsResult weakFund = new FundamentalsResult(
                true, "FY2025-26", new BigDecimal("840"), new BigDecimal("64"), new BigDecimal("6"),
                new BigDecimal("2.45"), new BigDecimal("3.1"), new BigDecimal("-14.2"), new BigDecimal("-4.5"),
                "Synthetic", true, "SYNTHETIC_TEST_DATA", null, now
        );
        SpikeEventDto spike = new SpikeEventDto(
                LocalDate.of(2026, 12, 21), 11.5, 1200000, 4.2, 5.1,
                SpikeClassification.SUSPICIOUS_NO_ANNOUNCEMENT, "Suspicious (No Official Announcement Found)",
                null, null, null, "No filing"
        );
        MarketActivityResult market = new MarketActivityResult(
                true, 30, 140.0, 9.0, 6.4, 82.0, List.of(), List.of(spike),
                "Checked", "OK", true, "SYNTHETIC_TEST_DATA", null, now
        );
        NewsItemDto hype = new NewsItemDto(
                "Guaranteed multibagger!", "https://news.google.com/x", "Google News RSS",
                now, NewsTag.PROMOTIONAL_HYPE, "Promotional Hype", "Hype signal", false
        );
        NewsCheckResult news = new NewsCheckResult(true, true, true, "All sources checked", List.of(hype), List.of(), now);

        ScoreBreakdown breakdown = service.score(
                verified, weakFund, market, news,
                65, RiskTolerance.AGGRESSIVE, now
        );
        assertEquals(30, breakdown.fundamentalsDeducted());
        assertEquals(20, breakdown.marketActivityDeducted());
        assertEquals(8, breakdown.promotionRiskDeducted());
        assertEquals(4, breakdown.profileMismatchDeducted());
        assertEquals(38, breakdown.totalScore());
        assertTrue(breakdown.evidence().stream().anyMatch(e ->
                "High Debt: This company relies heavily on borrowed money (Debt-to-Equity: 2.45)."
                        .equals(e.finding())));
        assertFalse(breakdown.partial());

        int evidenceSum = breakdown.evidence().stream().mapToInt(e -> e.pointsDeducted()).sum();
        assertEquals(breakdown.fundamentalsDeducted() + breakdown.marketActivityDeducted()
                + breakdown.promotionRiskDeducted() + breakdown.profileMismatchDeducted(), evidenceSum);
    }

    @Test
    void limitedHistoryAndUnverifiedNewsUsePlainLanguageFindings() {
        IdentityResult verified = new IdentityResult(
                VerificationStatus.VERIFIED_LISTED, "Verified Listed", "SYNTH",
                "SYNTH", "Synth Demo Corp", null, "NSE",
                1.0, null, false, true, "TEST_DATA", null, now
        );
        MarketActivityResult limitedMarket = new MarketActivityResult(
                true, 21, 240.0, 3.0, 1.25, 52.0, List.of(), List.of(),
                "Checked", "OK", true, "TEST_DATA", null, now
        );
        List<NewsItemDto> unverifiedItems = List.of(
                unverifiedNews("Mention one"),
                unverifiedNews("Mention two"),
                unverifiedNews("Mention three")
        );
        NewsCheckResult news = new NewsCheckResult(
                true, true, true, "All sources checked", unverifiedItems, List.of(), now
        );

        ScoreBreakdown breakdown = service.score(
                verified, FundamentalsResult.unavailable("Missing"), limitedMarket, news,
                null, null, now
        );

        assertTrue(breakdown.evidence().stream().anyMatch(e ->
                "Limited Price History: Fewer than 22 trading days of data are available, so price-spike checks are partial."
                        .equals(e.finding())));
        assertTrue(breakdown.evidence().stream().anyMatch(e ->
                "Unverified News: Found 3 news mentions that aren't backed by official exchange filings yet."
                        .equals(e.finding())));
    }

    private NewsItemDto unverifiedNews(String title) {
        return new NewsItemDto(
                title, "https://news.google.com/example", "Google News RSS",
                now, NewsTag.UNVERIFIED, "Unverified", "Unverified mention", false
        );
    }
}
