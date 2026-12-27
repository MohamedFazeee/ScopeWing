package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.dto.AnalyzeRequest;
import com.scopewing.dto.AnalyzeResponse;
import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.ScoreBreakdown;
import com.scopewing.dto.SummaryResult;
import com.scopewing.model.AnnouncementRecord;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.FundamentalsRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.model.VerificationStatus;
import com.scopewing.repository.AnnouncementRepository;
import com.scopewing.repository.AuditReportRepository;
import com.scopewing.repository.FundamentalsRepository;
import com.scopewing.repository.PriceDailyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class AnalysisOrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisOrchestratorService.class);

    public static final String DISCLAIMER =
            "ScopeWing provides automated educational risk analysis, not SEBI-registered investment advice or buy/sell recommendations.";

    private final IdentityService identityService;
    private final MarketDataService marketDataService;
    private final FundamentalsRepository fundamentalsRepository;
    private final PriceDailyRepository priceDailyRepository;
    private final AnnouncementRepository announcementRepository;
    private final AuditReportRepository auditReportRepository;
    private final AnomalyAnalysisService anomalyAnalysisService;
    private final NewsAnalysisService newsAnalysisService;
    private final SuitabilityScoringService scoringService;
    private final SummaryService summaryService;
    private final ObjectMapper objectMapper;

    public AnalysisOrchestratorService(
            IdentityService identityService,
            MarketDataService marketDataService,
            FundamentalsRepository fundamentalsRepository,
            PriceDailyRepository priceDailyRepository,
            AnnouncementRepository announcementRepository,
            AuditReportRepository auditReportRepository,
            AnomalyAnalysisService anomalyAnalysisService,
            NewsAnalysisService newsAnalysisService,
            SuitabilityScoringService scoringService,
            SummaryService summaryService,
            ObjectMapper objectMapper
    ) {
        this.identityService = identityService;
        this.marketDataService = marketDataService;
        this.fundamentalsRepository = fundamentalsRepository;
        this.priceDailyRepository = priceDailyRepository;
        this.announcementRepository = announcementRepository;
        this.auditReportRepository = auditReportRepository;
        this.anomalyAnalysisService = anomalyAnalysisService;
        this.newsAnalysisService = newsAnalysisService;
        this.scoringService = scoringService;
        this.summaryService = summaryService;
        this.objectMapper = objectMapper;
    }

    public AnalyzeResponse analyze(AnalyzeRequest request, String ownerEmail) {
        Instant now = Instant.now();
        String reportId = UUID.randomUUID().toString();

        IdentityResult identity = identityService.verify(request.query(), request.cin());
        MarketQuoteResponse yahooQuote = null;
        boolean isYahooListingMatch = identity.status() == VerificationStatus.YAHOO_LISTING_MATCH;
        if (identity.status() == VerificationStatus.NOT_FOUND || isYahooListingMatch) {
            yahooQuote = marketDataService.getQuote(request.query());
            if (!isYahooListingMatch && "LIVE_YAHOO".equals(yahooQuote.dataSource())) {
                identity = yahooListingMatch(request.query(), yahooQuote, now);
            }
        }

        FundamentalsResult fundamentals = FundamentalsResult.unavailable("Not available for this lookup.");
        MarketActivityResult marketActivity = new MarketActivityResult(
                false, 0, null, null, null, null, List.of(), List.of(),
                "Unchecked", "Market activity skipped for unverified or lookalike query.",
                false, "Not available", null, now
        );
        NewsCheckResult news = new NewsCheckResult(
                false, false, false, "Unchecked", List.of(),
                List.of("News check skipped for unverified or lookalike query."), now
        );

        boolean syntheticData = identity.synthetic();

        if (identity.status() == VerificationStatus.VERIFIED_LISTED || identity.status() == VerificationStatus.UNLISTED) {
            String symbol = identity.matchedSymbol();
            CompanyRecord matchedCompany = new CompanyRecord(
                    symbol, identity.matchedCin(), identity.matchedName(),
                    identity.exchange(), identity.status().name(),
                    identity.synthetic(), identity.sourceName(), identity.sourceUrl(), now
            );

            fundamentals = loadFundamentals(symbol);
            syntheticData = syntheticData || fundamentals.synthetic();

            List<AnnouncementRecord> announcements = List.of();
            boolean officialDbChecked = false;
            try {
                announcements = announcementRepository.findBySymbolOrderByPublishedDesc(symbol);
                officialDbChecked = true;
                syntheticData = syntheticData || announcements.stream().anyMatch(AnnouncementRecord::synthetic);
            } catch (Exception ex) {
                log.warn("Announcement DB unavailable for symbol {}: {}", symbol, ex.getClass().getSimpleName());
            }

            List<PriceDailyRecord> prices = List.of();
            try {
                prices = priceDailyRepository.findBySymbolOrderByDateAsc(symbol);
                syntheticData = syntheticData || prices.stream().anyMatch(PriceDailyRecord::synthetic);
            } catch (Exception ex) {
                log.warn("Price DB unavailable for symbol {}: {}", symbol, ex.getClass().getSimpleName());
            }

            marketActivity = anomalyAnalysisService.analyze(
                    prices,
                    announcements,
                    officialDbChecked,
                    officialDbChecked ? "Official store checked" : "Unchecked",
                    now
            );

            news = newsAnalysisService.checkNews(matchedCompany, announcements, officialDbChecked, now);
        } else if (identity.status() == VerificationStatus.YAHOO_LISTING_MATCH && yahooQuote != null) {
            MarketQuoteResponse matchedQuote = yahooQuote;
            String matchedSymbol = identity.matchedSymbol();
            CompanyRecord matchedCompany = new CompanyRecord(
                    matchedSymbol, null, identity.matchedName(), identity.exchange(),
                    "YAHOO_LISTING_MATCH", false, identity.sourceName(), identity.sourceUrl(), now
            );
            fundamentals = yahooFundamentals(matchedQuote.fundamentals(), matchedQuote.sourceUrl(), now);
            List<PriceDailyRecord> prices = matchedQuote.priceSeries().stream()
                    .map(point -> new PriceDailyRecord(
                            matchedSymbol, point.date(), point.open(), point.high(), point.low(),
                            point.close(), point.volume(), false, "Yahoo Finance", matchedQuote.sourceUrl()
                    ))
                    .toList();
            marketActivity = anomalyAnalysisService.analyze(
                    prices, List.of(), false, "Official announcements not verified", now
            );
            news = newsAnalysisService.checkNews(matchedCompany, List.of(), false, now);
        }

        ScoreBreakdown score = scoringService.score(
                identity, fundamentals, marketActivity, news,
                request.age(), request.risk(), now
        );

        SummaryResult summary = summaryService.summarize(
                identity, fundamentals, marketActivity, news, score,
                request.age(), request.risk(), now
        );

        AnalyzeResponse response = new AnalyzeResponse(
                reportId,
                now,
                request.age(),
                request.risk(),
                request.allocationAmount(),
                syntheticData,
                identity,
                fundamentals,
                marketActivity,
                news,
                score,
                summary,
                DISCLAIMER
        );

        persistReportSafely(response, ownerEmail);
        return response;
    }

    public Optional<AnalyzeResponse> getReport(String id, String ownerEmail) {
        if (id == null || !isValidUuid(id)) {
            return Optional.empty();
        }
        try {
            Optional<String> json = auditReportRepository.findReportJsonByIdAndOwnerEmail(id, ownerEmail);
            if (json.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json.get(), AnalyzeResponse.class));
        } catch (Exception ex) {
            log.warn("Failed to read audit report: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private FundamentalsResult loadFundamentals(String symbol) {
        try {
            Optional<FundamentalsRecord> opt = fundamentalsRepository.findLatestBySymbol(symbol);
            if (opt.isEmpty()) {
                return FundamentalsResult.unavailable("No fundamentals record imported for this symbol.");
            }

            FundamentalsRecord f = opt.get();
            return new FundamentalsResult(
                    true,
                    f.periodLabel(),
                    f.marketCapCr(),
                    f.peRatio(),
                    f.pbRatio(),
                    f.debtToEquity(),
                    f.roePct(),
                    f.revenueGrowthYoyPct(),
                    f.netMarginPct(),
                    f.synthetic() ? "Synthetic test fundamentals — for demo verification only." : "Imported fundamentals record.",
                    f.synthetic(),
                    f.sourceName(),
                    f.sourceUrl(),
                    f.fetchedAt()
            );
        } catch (Exception ex) {
            log.warn("Fundamentals DB unavailable for symbol {}: {}", symbol, ex.getClass().getSimpleName());
            return FundamentalsResult.unavailable("Fundamentals data source is currently unavailable.");
        }
    }

    private static IdentityResult yahooListingMatch(String query, MarketQuoteResponse quote, Instant checkedAt) {
        return new IdentityResult(
                VerificationStatus.YAHOO_LISTING_MATCH,
                VerificationStatus.YAHOO_LISTING_MATCH.getLabel(),
                query,
                quote.symbol(),
                quote.companyName(),
                null,
                quote.exchange(),
                null,
                "Yahoo Finance maps this ticker to an NSE/BSE equity; this is not exchange or regulator verification.",
                false,
                false,
                "Yahoo Finance Symbol Search",
                quote.sourceUrl(),
                checkedAt
        );
    }

    private static FundamentalsResult yahooFundamentals(
            CompanyFundamentalsDto fundamentals, String sourceUrl, Instant fetchedAt
    ) {
        if (fundamentals == null) {
            return FundamentalsResult.unavailable("Yahoo Finance fundamentals are not available for this ticker.");
        }
        boolean hasValues = fundamentals.marketCap() != null || fundamentals.peRatio() != null
                || fundamentals.pbRatio() != null || fundamentals.debtToEquity() != null
                || fundamentals.roePct() != null;
        if (!hasValues) {
            return FundamentalsResult.unavailable("Yahoo Finance fundamentals are not available for this ticker.");
        }
        return new FundamentalsResult(
                true,
                "Latest Yahoo Finance",
                fundamentals.marketCap() == null ? null
                        : fundamentals.marketCap().divide(java.math.BigDecimal.valueOf(10_000_000), 2,
                                java.math.RoundingMode.HALF_UP),
                fundamentals.peRatio(),
                fundamentals.pbRatio(),
                fundamentals.debtToEquity(),
                fundamentals.roePct(),
                null,
                null,
                "Yahoo Finance fundamentals; unavailable ratios remain blank.",
                false,
                "Yahoo Finance",
                sourceUrl,
                fetchedAt
        );
    }

    public List<com.scopewing.dto.ReportSummaryDto> getReports(String ownerEmail) {
        return auditReportRepository.findReportSummariesByOwnerEmail(ownerEmail);
    }

    private void persistReportSafely(AnalyzeResponse response, String ownerEmail) {
        try {
            String json = objectMapper.writeValueAsString(response);
            auditReportRepository.save(
                    response.reportId(),
                    response.identity().matchedSymbol(),
                    response.score().totalScore(),
                    json,
                    ownerEmail
            );
        } catch (Exception ex) {
            log.warn("Could not persist audit report {}: {}", response.reportId(), ex.getClass().getSimpleName());
        }
    }

    private static boolean isValidUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
