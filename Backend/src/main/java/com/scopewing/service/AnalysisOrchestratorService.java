package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.dto.AnalyzeRequest;
import com.scopewing.dto.AnalyzeResponse;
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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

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
        boolean marketQuoteLoaded = false;
        if (identity.status() == VerificationStatus.NOT_FOUND) {
            try {
                MarketQuoteResponse liveQuote = marketDataService.getQuote(request.query());
                marketQuoteLoaded = true;
                if ("LIVE_ANGEL_ONE".equals(liveQuote.dataSource())) {
                    identity = exchangeListingMatch(request.query(), liveQuote, now);
                }
            } catch (ResponseStatusException ex) {
                if (ex.getStatusCode() != HttpStatus.NOT_FOUND) {
                    throw ex;
                }
            }
        }
        if (identity.status() == VerificationStatus.VERIFIED_LISTED
                || identity.status() == VerificationStatus.EXCHANGE_LISTING_MATCH) {
            if (!marketQuoteLoaded) {
                marketDataService.getQuote(identity.matchedSymbol());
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

        if (identity.status() == VerificationStatus.VERIFIED_LISTED
                || identity.status() == VerificationStatus.UNLISTED
                || identity.status() == VerificationStatus.EXCHANGE_LISTING_MATCH) {
            String symbol = identity.matchedSymbol();
            CompanyRecord matchedCompany = new CompanyRecord(
                    symbol, identity.matchedCin(), identity.matchedName(),
                    identity.exchange(), identity.status().name(),
                    identity.synthetic(), identity.sourceName(), identity.sourceUrl(), now
            );

            fundamentals = identity.status() == VerificationStatus.EXCHANGE_LISTING_MATCH
                    ? FundamentalsResult.unavailable("Live quote data does not include company fundamentals.")
                    : loadFundamentals(symbol);
            syntheticData = syntheticData || fundamentals.synthetic();

            List<AnnouncementRecord> announcements = List.of();
            boolean officialDbChecked = false;
            try {
                announcements = announcementRepository.findBySymbolOrderByPublishedDesc(symbol).stream()
                        .filter(announcement -> !announcement.synthetic())
                        .toList();
                officialDbChecked = true;
            } catch (Exception ex) {
                log.warn("Announcement DB unavailable for symbol {}: {}", symbol, ex.getClass().getSimpleName());
            }

            List<PriceDailyRecord> prices = List.of();
            try {
                prices = priceDailyRepository.findBySymbolOrderByDateAsc(symbol).stream()
                        .filter(price -> !price.synthetic())
                        .filter(price -> "Live Market Data".equalsIgnoreCase(price.sourceName()))
                        .toList();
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
            if (f.synthetic()) {
                return FundamentalsResult.unavailable("Imported fundamentals are not available for this listing.");
            }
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
                    "Imported fundamentals record.",
                    false,
                    f.sourceName(),
                    f.sourceUrl(),
                    f.fetchedAt()
            );
        } catch (Exception ex) {
            log.warn("Fundamentals DB unavailable for symbol {}: {}", symbol, ex.getClass().getSimpleName());
            return FundamentalsResult.unavailable("Fundamentals data source is currently unavailable.");
        }
    }

    private static IdentityResult exchangeListingMatch(String query, MarketQuoteResponse quote, Instant checkedAt) {
        String matchedSymbol = quote.symbol().replaceFirst("(?i)-(EQ|BE|BL|BZ)$", "");
        return new IdentityResult(
                VerificationStatus.EXCHANGE_LISTING_MATCH,
                VerificationStatus.EXCHANGE_LISTING_MATCH.getLabel(),
                query,
                matchedSymbol,
                quote.companyName(),
                null,
                quote.exchange(),
                null,
                "The symbol matches an exchange instrument listing; company registration details are not verified.",
                false,
                false,
                "Live Market Data",
                null,
                checkedAt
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
