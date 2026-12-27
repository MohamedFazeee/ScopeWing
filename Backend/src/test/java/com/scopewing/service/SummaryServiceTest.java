package com.scopewing.service;

import com.scopewing.client.GeminiClient;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.ScoreBreakdown;
import com.scopewing.dto.SummaryResult;
import com.scopewing.model.RiskTolerance;
import com.scopewing.model.VerificationStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SummaryServiceTest {

    private final Instant now = Instant.parse("2026-12-25T00:00:00Z");

    @Test
    void worksWithoutGeminiApiKeyUsingTemplateFallback() {
        GeminiClient gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(false);

        SummaryService service = new SummaryService(gemini);
        SummaryResult result = service.summarize(
                verifiedIdentity(), FundamentalsResult.unavailable("Missing"), market(), news(),
                score(), 35, RiskTolerance.MODERATE, now
        );
        assertEquals("template", result.generator());
        assertTrue(result.fallbackUsed());
        assertTrue(result.text().contains("80/100"));
        assertFalse(SummaryService.containsAdviceWording(result.text()));
    }

    @Test
    void rejectsGeminiAdviceWordingAndFallsBackToTemplate() throws Exception {
        GeminiClient gemini = mock(GeminiClient.class);
        when(gemini.isConfigured()).thenReturn(true);
        when(gemini.generateSummary(anyString(), anyString()))
                .thenReturn("This looks strong, you should buy this stock with a target price of 650.");

        SummaryService service = new SummaryService(gemini);
        SummaryResult result = service.summarize(
                verifiedIdentity(), FundamentalsResult.unavailable("Missing"), market(), news(),
                score(), 35, RiskTolerance.MODERATE, now
        );
        assertEquals("template", result.generator());
        assertTrue(result.fallbackUsed());
        assertTrue(result.fallbackReason().contains("advice-wording"));
    }

    @Test
    void sanitizedPayloadUsesOnlyAgeAndRiskProfileContext() {
        GeminiClient gemini = mock(GeminiClient.class);
        SummaryService service = new SummaryService(gemini);
        String payload = service.buildSanitizedFactsPayload(
                verifiedIdentity(), FundamentalsResult.unavailable("Missing"), market(), news(),
                score(), 35, RiskTolerance.MODERATE
        );
        assertTrue(payload.contains("Profile: age 35, risk tolerance MODERATE"));
        assertFalse(payload.toLowerCase().contains("capital"));
    }

    @Test
    void missingProfileProducesNeutralSummaryAndPayload() {
        SummaryService service = new SummaryService(mock(GeminiClient.class));
        SummaryResult result = service.summarize(
                verifiedIdentity(), FundamentalsResult.unavailable("Missing"), market(), news(),
                score(), null, null, now
        );
        String payload = service.buildSanitizedFactsPayload(
                verifiedIdentity(), FundamentalsResult.unavailable("Missing"), market(), news(),
                score(), null, null
        );

        assertTrue(result.text().contains("No age or risk profile is set"));
        assertTrue(payload.contains("Profile: age not set, risk tolerance not set"));
    }

    private IdentityResult verifiedIdentity() {
        return new IdentityResult(
                VerificationStatus.VERIFIED_LISTED, "Verified Listed", "SYNTHALPHA",
                "SYNTHALPHA", "SynthAlpha Demo Industries", "L99999XX2020SYN000001", "NSE",
                1.0, null, false, true, "SYNTHETIC_TEST_DATA", null, now
        );
    }

    private MarketActivityResult market() {
        return new MarketActivityResult(true, 30, 510.0, 4.5, 0.88, 55.0, List.of(), List.of(), "Checked", "OK", true, "SYNTHETIC_TEST_DATA", null, now);
    }

    private NewsCheckResult news() {
        return new NewsCheckResult(true, true, true, "All sources checked", List.of(), List.of(), now);
    }

    private ScoreBreakdown score() {
        return new ScoreBreakdown(80, true, false, 0, 10, 10, 0, "Lower Observed Risk Signals (Partial)", "Partial", List.of());
    }
}
