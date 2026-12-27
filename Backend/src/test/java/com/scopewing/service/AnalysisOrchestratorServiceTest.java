package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.dto.AnalyzeRequest;
import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.PricePointDto;
import com.scopewing.dto.ScoreBreakdown;
import com.scopewing.dto.SummaryResult;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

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
    void analyzesYahooMatchedStockWithSubmittedProfileWithoutUsingAccountProfile() {
        Instant now = Instant.parse("2026-12-27T00:00:00Z");
        IdentityResult notFound = new IdentityResult(
                VerificationStatus.NOT_FOUND, "Not Found", "INFY.NS",
                null, null, null, null, null, null, false, false,
                "Company Master DB", null, now
        );
        when(identityService.verify("INFY.NS", null)).thenReturn(notFound);
        PricePointDto point = new PricePointDto(LocalDate.of(2026, 12, 24),
                new BigDecimal("100"), new BigDecimal("105"), new BigDecimal("99"),
                new BigDecimal("103"), 1200, null, null, null, false);
        MarketQuoteResponse quote = new MarketQuoteResponse(
                "INFY", "Infosys Limited", "NSE", new BigDecimal("103"), new BigDecimal("100"),
                new BigDecimal("3"), 1200, point.date(), "Yahoo Finance", "LIVE_YAHOO",
                "https://finance.yahoo.com/quote/INFY.NS/", "MISS", false, List.of(point),
                new CompanyFundamentalsDto(new BigDecimal("1000000000"), new BigDecimal("20"),
                        new BigDecimal("5"), new BigDecimal("15"), new BigDecimal("0.2"))
        );
        when(marketDataService.getQuote("INFY.NS")).thenReturn(quote);
        MarketActivityResult market = new MarketActivityResult(
                true, 1, 103.0, null, null, null, List.of(point), List.of(),
                "Unchecked", "One live session", false, "Yahoo Finance", quote.sourceUrl(), now
        );
        when(anomalyAnalysisService.analyze(anyList(), eq(List.of()), eq(false),
                eq("Official announcements not verified"), any(Instant.class))).thenReturn(market);
        NewsCheckResult news = new NewsCheckResult(false, false, false, "Unchecked", List.of(), List.of(), now);
        when(newsAnalysisService.checkNews(any(), eq(List.of()), eq(false), any(Instant.class))).thenReturn(news);
        ScoreBreakdown score = new ScoreBreakdown(82, true, false, 0, 0, 0, 0,
                "Lower Observed Risk Signals (Partial)", "Partial data", List.of());
        when(scoringService.score(any(), any(), any(), any(), eq(34), eq(RiskTolerance.MODERATE),
                any(Instant.class))).thenReturn(score);
        SummaryResult summary = new SummaryResult("Yahoo match context", "template", true, null, now);
        when(summaryService.summarize(any(), any(), any(), any(), eq(score), eq(34),
                eq(RiskTolerance.MODERATE), any(Instant.class))).thenReturn(summary);

        AnalysisOrchestratorService service = new AnalysisOrchestratorService(
                identityService, marketDataService, fundamentalsRepository, priceDailyRepository,
                announcementRepository, auditReportRepository, anomalyAnalysisService,
                newsAnalysisService, scoringService, summaryService, new ObjectMapper().findAndRegisterModules()
        );
        BigDecimal allocation = new BigDecimal("25000.50");
        var response = service.analyze(new AnalyzeRequest(
                "INFY.NS", null, 34, RiskTolerance.MODERATE, allocation
        ), "person@example.com");

        assertEquals(VerificationStatus.YAHOO_LISTING_MATCH, response.identity().status());
        assertEquals("INFY", response.identity().matchedSymbol());
        assertEquals(34, response.age());
        assertEquals(RiskTolerance.MODERATE, response.riskTolerance());
        assertEquals(allocation, response.allocationAmount());
        assertEquals(new BigDecimal("100.00"), response.fundamentals().marketCapCr());

        ArgumentCaptor<IdentityResult> identity = ArgumentCaptor.forClass(IdentityResult.class);
        verify(scoringService).score(identity.capture(), any(FundamentalsResult.class),
                eq(market), eq(news), eq(34), eq(RiskTolerance.MODERATE), any(Instant.class));
        assertEquals(VerificationStatus.YAHOO_LISTING_MATCH, identity.getValue().status());
    }
}
