package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.dto.AnalyzeRequest;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.PricePointDto;
import com.scopewing.dto.ScoreBreakdown;
import com.scopewing.dto.SummaryResult;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.model.RiskTolerance;
import com.scopewing.model.VerificationStatus;
import com.scopewing.repository.AnnouncementRepository;
import com.scopewing.repository.AuditReportRepository;
import com.scopewing.repository.FundamentalsRepository;
import com.scopewing.repository.PriceDailyRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalysisOrchestratorServiceTest {

    @Mock private IdentityService identityService;
    @Mock private MarketDataService marketDataService;
    @Mock private FundamentalsRepository fundamentalsRepository;
    @Mock private PriceDailyRepository priceDailyRepository;
    @Mock private AnnouncementRepository announcementRepository;
    @Mock private AuditReportRepository auditReportRepository;
    @Mock private AnomalyAnalysisService anomalyAnalysisService;
    @Mock private NewsAnalysisService newsAnalysisService;
    @Mock private SuitabilityScoringService scoringService;
    @Mock private SummaryService summaryService;

    @Test
    void analyzesAngelMatchedStockWithSubmittedProfileWithoutUsingAccountProfile() {
        Instant now = Instant.parse("2026-12-27T00:00:00Z");
        IdentityResult notFound = new IdentityResult(
                VerificationStatus.NOT_FOUND, "Not Found", "INFY-EQ",
                null, null, null, null, null, null, false, false,
                "Company Master DB", null, now
        );
        when(identityService.verify("INFY-EQ", null)).thenReturn(notFound);
        PricePointDto point = new PricePointDto(LocalDate.of(2026, 12, 24),
                new BigDecimal("100"), new BigDecimal("105"), new BigDecimal("99"),
                new BigDecimal("103"), 1200, null, null, null, false);
        MarketQuoteResponse quote = new MarketQuoteResponse(
                "INFY-EQ", "Infosys Limited", "NSE", new BigDecimal("103"), new BigDecimal("100"),
                new BigDecimal("3"), 1200, point.date(), "Live Market Data", "LIVE_ANGEL_ONE",
                null, "MISS", false, List.of(point), null, "EQUITY",
                new BigDecimal("101"), new BigDecimal("104"), new BigDecimal("99")
        );
        when(marketDataService.getQuote("INFY-EQ")).thenReturn(quote);
        PriceDailyRecord price = new PriceDailyRecord(
                "INFY", point.date(), point.open(), point.high(), point.low(), point.close(),
                point.volume(), false, "Live Market Data", null
        );
        when(announcementRepository.findBySymbolOrderByPublishedDesc("INFY")).thenReturn(List.of());
        when(priceDailyRepository.findBySymbolOrderByDateAsc("INFY")).thenReturn(List.of(price));
        MarketActivityResult market = new MarketActivityResult(
                true, 1, 103.0, null, null, null, List.of(point), List.of(),
                "Checked", "One live session", false, "Live Market Data", null, now
        );
        when(anomalyAnalysisService.analyze(anyList(), eq(List.of()), eq(true),
                eq("Official store checked"), any(Instant.class))).thenReturn(market);
        NewsCheckResult news = new NewsCheckResult(false, false, false, "Unchecked", List.of(), List.of(), now);
        when(newsAnalysisService.checkNews(any(), eq(List.of()), eq(true), any(Instant.class))).thenReturn(news);
        ScoreBreakdown score = new ScoreBreakdown(82, true, false, 0, 0, 0, 0,
                "Lower Observed Risk Signals (Partial)", "Partial data", List.of());
        when(scoringService.score(any(), any(), any(), any(), eq(34), eq(RiskTolerance.MODERATE),
                any(Instant.class))).thenReturn(score);
        SummaryResult summary = new SummaryResult("Exchange listing context", "template", true, null, now);
        when(summaryService.summarize(any(), any(), any(), any(), eq(score), eq(34),
                eq(RiskTolerance.MODERATE), any(Instant.class))).thenReturn(summary);

        AnalysisOrchestratorService service = new AnalysisOrchestratorService(
                identityService, marketDataService, fundamentalsRepository, priceDailyRepository,
                announcementRepository, auditReportRepository, anomalyAnalysisService,
                newsAnalysisService, scoringService, summaryService, new ObjectMapper().findAndRegisterModules()
        );
        BigDecimal allocation = new BigDecimal("25000.50");
        var response = service.analyze(new AnalyzeRequest(
                "INFY-EQ", null, 34, RiskTolerance.MODERATE, allocation
        ), "person@example.com");

        assertEquals(VerificationStatus.EXCHANGE_LISTING_MATCH, response.identity().status());
        assertEquals("INFY", response.identity().matchedSymbol());
        assertEquals(34, response.age());
        assertEquals(RiskTolerance.MODERATE, response.riskTolerance());
        assertEquals(allocation, response.allocationAmount());
        assertFalse(response.fundamentals().available());

        ArgumentCaptor<IdentityResult> identity = ArgumentCaptor.forClass(IdentityResult.class);
        verify(scoringService).score(identity.capture(), any(FundamentalsResult.class),
                eq(market), eq(news), eq(34), eq(RiskTolerance.MODERATE), any(Instant.class));
        assertEquals(VerificationStatus.EXCHANGE_LISTING_MATCH, identity.getValue().status());
        verify(fundamentalsRepository, org.mockito.Mockito.never()).findLatestBySymbol("INFY");
    }
}
