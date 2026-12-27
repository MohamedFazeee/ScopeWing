package com.scopewing.service;

import com.scopewing.client.YahooFinanceClient;
import com.scopewing.client.YahooFinanceClient.YahooFundamentals;
import com.scopewing.client.YahooFinanceClient.YahooListing;
import com.scopewing.client.YahooFinanceClient.YahooMarketData;
import com.scopewing.client.AngelOneMarketDataClient;
import com.scopewing.client.AngelOneMarketDataClient.AngelQuote;
import com.scopewing.config.AppProperties;
import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.dto.CompanySearchResultDto;
import com.scopewing.dto.MarketActivityResult;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.PricePointDto;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.FundamentalsRecord;
import com.scopewing.model.MarketQuoteCacheRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.FundamentalsRepository;
import com.scopewing.repository.MarketQuoteCacheRepository;
import com.scopewing.repository.PriceDailyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import com.scopewing.service.AngelOneScripService.AngelInstrument;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class MarketDataService {

    private static final Logger log = LoggerFactory.getLogger(MarketDataService.class);
    private static final String YAHOO_FUNDAMENTALS_PERIOD = "YAHOO_CURRENT";
    private static final Duration FUNDAMENTALS_CACHE_TTL = Duration.ofHours(1);
    private static final Duration ANGEL_QUOTE_CACHE_TTL = Duration.ofSeconds(20);
    private static final Duration ANGEL_HISTORY_CACHE_TTL = Duration.ofHours(1);
    private static final BigDecimal CRORE = BigDecimal.valueOf(10_000_000);
    private static final Map<String, String> COMPANY_ALIASES = Map.of(
            "zomato", "ETERNAL.NS",
            "zomato limited", "ETERNAL.NS"
    );

    private final CompanyRepository companyRepository;
    private final PriceDailyRepository priceRepository;
    private final FundamentalsRepository fundamentalsRepository;
    private final MarketQuoteCacheRepository quoteCacheRepository;
    private final YahooFinanceClient yahooClient;
    private final AngelOneAuthService angelAuthService;
    private final AngelOneScripService angelScripService;
    private final AngelOneMarketDataClient angelMarketDataClient;
    private final AnomalyAnalysisService anomalyAnalysisService;
    private final int cacheTtlMinutes;
    private final ConcurrentMap<String, CachedQuote> memoryCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedCompany> companyResolutionCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedFundamentals> fundamentalsCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedAngelQuote> angelQuoteCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedAngelHistory> angelHistoryCache = new ConcurrentHashMap<>();

    public MarketDataService(
            CompanyRepository companyRepository,
            PriceDailyRepository priceRepository,
            FundamentalsRepository fundamentalsRepository,
            MarketQuoteCacheRepository quoteCacheRepository,
            YahooFinanceClient yahooClient,
            AnomalyAnalysisService anomalyAnalysisService,
            AppProperties properties
    ) {
        this(companyRepository, priceRepository, fundamentalsRepository, quoteCacheRepository, yahooClient,
                anomalyAnalysisService, null, null, null, properties);
    }

    @Autowired
    public MarketDataService(
            CompanyRepository companyRepository,
            PriceDailyRepository priceRepository,
            FundamentalsRepository fundamentalsRepository,
            MarketQuoteCacheRepository quoteCacheRepository,
            YahooFinanceClient yahooClient,
            AnomalyAnalysisService anomalyAnalysisService,
            AngelOneAuthService angelAuthService,
            AngelOneScripService angelScripService,
            AngelOneMarketDataClient angelMarketDataClient,
            AppProperties properties
    ) {
        this.companyRepository = companyRepository;
        this.priceRepository = priceRepository;
        this.fundamentalsRepository = fundamentalsRepository;
        this.quoteCacheRepository = quoteCacheRepository;
        this.yahooClient = yahooClient;
        this.angelAuthService = angelAuthService;
        this.angelScripService = angelScripService;
        this.angelMarketDataClient = angelMarketDataClient;
        this.anomalyAnalysisService = anomalyAnalysisService;
        int configuredTtl = properties != null ? properties.cacheTtlMinutes() : 5;
        this.cacheTtlMinutes = Math.max(2, Math.min(5, configuredTtl));
    }

    public MarketQuoteResponse getQuote(String rawSymbol) {
        String query = rawSymbol == null ? "" : rawSymbol.trim();
        if (query.isEmpty() || query.length() > 100
                || !query.matches("[A-Za-z0-9^=][A-Za-z0-9^= .&'()._-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid company name or ticker symbol.");
        }

        if (isAngelOneConfigured()) {
            try {
                Optional<AngelInstrument> matched = angelScripService.find(resolveAlias(query));
                if (matched.isPresent()) {
                    AngelInstrument instrument = matched.get();
                    try {
                        return getAngelQuote(instrument);
                    } catch (IOException | InterruptedException ex) {
                        if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                        log.warn("Angel One market lookup failed for {} ({}): {}; trying Yahoo Finance fallback.",
                                instrument.symbol(), ex.getClass().getSimpleName(), ex.getMessage());
                        CompanyRecord fallbackCompany = companyFromAngel(instrument);
                        if ("EQUITY".equals(instrument.assetType()) || "ETF".equals(instrument.assetType())) {
                            return getYahooQuote(fallbackCompany);
                        }
                        CompanyRecord yahooCompany = resolveCompany(query);
                        if (yahooCompany != null) return getYahooQuote(yahooCompany);
                        return previewFallback(query, instrument.displayName(), marketSymbol(instrument),
                                instrument.exchange(), instrument.assetType());
                    }
                }
            } catch (IOException ex) {
                log.warn("Angel One instrument lookup failed for {} ({}): {}; trying Yahoo Finance.",
                        query, ex.getClass().getSimpleName(), ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("Angel One instrument lookup was interrupted for {}; trying Yahoo Finance.", query);
            }
        }

        CompanyRecord company = resolveCompany(query);
        if (company == null) {
            return previewFallback(query, query, null, null);
        }
        return getYahooQuote(company);
    }

    private MarketQuoteResponse getYahooQuote(CompanyRecord company) {
        Instant now = Instant.now();
        CachedQuote inMemory = memoryCache.get(memoryKey(company.symbol(), company.exchange()));
        if (inMemory != null && inMemory.expiresAt().isAfter(now)) {
            return toResponse(company, inMemory.records(), inMemory.source(), "HIT",
                    inMemory.dataSource(), inMemory.marketData());
        }

        List<PriceDailyRecord> cached = readDatabaseCache(company.symbol());
        Optional<MarketQuoteCacheRecord> cachedQuote = cached.isEmpty()
                ? Optional.empty() : readDatabaseQuoteCache(company.symbol());
        boolean hasPreviewData = company.synthetic() || cached.stream().anyMatch(PriceDailyRecord::synthetic);
        if (hasPreviewData) {
            if (cached.isEmpty()) {
                return previewFallback(company.symbol(), company.name(), company.symbol(), company.exchange(),
                        assetType(company));
            }
            return toResponse(company, cached, "Synthetic preview data", "PREVIEW", "PREVIEW_FALLBACK");
        }

        if (!cached.isEmpty() && cachedQuote.filter(record -> isDatabaseQuoteFresh(record, now)).isPresent()) {
            String source = cached.get(cached.size() - 1).sourceName();
            YahooMarketData marketData = toYahooMarketData(cached, cachedQuote.orElseThrow());
            MarketQuoteResponse response = toResponse(company, cached, source, "HIT", "LIVE_YAHOO", marketData);
            cacheQuote(company, cached, source, "LIVE_YAHOO", now, marketData);
            return response;
        }

        try {
            YahooMarketData yahooData = yahooClient.fetchMarketData(company);
            if (yahooData == null || yahooData.history() == null || yahooData.history().isEmpty()) {
                throw new IOException("Yahoo Finance returned no daily price history.");
            }
            List<PriceDailyRecord> fresh = yahooData.history();
            String source = fresh.get(fresh.size() - 1).sourceName();
            cacheQuote(company, fresh, source, "LIVE_YAHOO", now, yahooData);
            writeDatabaseCache(fresh);
            writeDatabaseQuoteCache(company, fresh, yahooData);
            return toResponse(company, fresh, source, "MISS", "LIVE_YAHOO", yahooData);
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Yahoo Finance market lookup failed for {} ({}): {}",
                    company.symbol(), ex.getClass().getSimpleName(), ex.getMessage());
            if (!cached.isEmpty()) {
                log.warn("Serving stale MySQL market cache for {} after the Yahoo Finance failure.", company.symbol());
                YahooMarketData staleMarketData = cachedQuote
                        .map(record -> toYahooMarketData(cached, record))
                        .orElse(null);
                return toResponse(company, cached, "Yahoo Finance (cached)", "STALE", "LIVE_YAHOO", staleMarketData);
            }
            log.warn("No cached market history is available for {}; serving an empty preview fallback.",
                    company.symbol());
            return previewFallback(company.symbol(), company.name(), company.symbol(), company.exchange(),
                    assetType(company));
        }
    }

    public List<CompanySearchResultDto> searchCompanies(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.length() < 2 || query.length() > 100
                || !query.matches("[A-Za-z0-9^=][A-Za-z0-9^= .&'()._-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter at least two valid search characters.");
        }
        String resolvedQuery = resolveAlias(query);
        if (isAngelOneConfigured()) {
            try {
                List<AngelInstrument> instruments = angelScripService.search(resolvedQuery);
                if (!instruments.isEmpty()) {
                    return instruments.stream()
                            .map(instrument -> new CompanySearchResultDto(
                                    instrument.symbol(), instrument.displayName(), instrument.exchange(),
                                    instrument.assetType()))
                            .toList();
                }
            } catch (IOException ex) {
                log.warn("Angel One instrument search failed for {} ({}); trying Yahoo Finance: {}",
                        query, ex.getClass().getSimpleName(), ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                log.warn("Angel One instrument search was interrupted for {}; trying Yahoo Finance.", query);
            }
        }
        try {
            List<YahooListing> listings = yahooClient.searchListings(resolvedQuery);
            if (!resolvedQuery.equals(query)) {
                listings = listings.stream()
                        .filter(listing -> listing.yahooSymbol().equalsIgnoreCase(resolvedQuery))
                        .toList();
            }
            return listings.stream()
                    .map(listing -> new CompanySearchResultDto(
                            listing.yahooSymbol(), listing.companyName(), listing.exchange(), listing.assetType()))
                    .toList();
        } catch (IOException ex) {
            log.warn("Yahoo Finance company search failed ({}): {}", ex.getClass().getSimpleName(), ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Company search is temporarily unavailable.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Yahoo Finance company search was interrupted.");
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Company search is temporarily unavailable.");
        }
    }

    private boolean isAngelOneConfigured() {
        return angelAuthService != null && angelAuthService.isConfigured()
                && angelScripService != null && angelMarketDataClient != null;
    }

    private MarketQuoteResponse getAngelQuote(AngelInstrument instrument)
            throws IOException, InterruptedException {
        String symbol = marketSymbol(instrument);
        CompanyRecord company = companyFromAngel(instrument);
        try {
            companyRepository.insertYahooListingIfAbsent(company);
        } catch (DataAccessException ex) {
            log.warn("Could not store Angel One instrument {} in the company master: {}",
                    instrument.symbol(), ex.getMessage());
        }

        String cacheKey = instrument.exchange() + ":" + instrument.token();
        Instant now = Instant.now();
        CachedAngelQuote cached = angelQuoteCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return toAngelResponse(instrument, company, cached.quote(), cached.history(), "HIT");
        }

        AngelQuote quote = angelMarketDataClient.fetchQuote(instrument);
        List<PriceDailyRecord> history = loadAngelHistory(instrument, symbol);
        angelQuoteCache.put(cacheKey, new CachedAngelQuote(
                quote, history, Instant.now().plus(ANGEL_QUOTE_CACHE_TTL)));
        return toAngelResponse(instrument, company, quote, history, "MISS");
    }

    private List<PriceDailyRecord> loadAngelHistory(AngelInstrument instrument, String symbol)
            throws InterruptedException {
        String cacheKey = instrument.exchange() + ":" + instrument.token();
        Instant now = Instant.now();
        CachedAngelHistory inMemory = angelHistoryCache.get(cacheKey);
        if (inMemory != null && inMemory.expiresAt().isAfter(now)) {
            return inMemory.records();
        }

        List<PriceDailyRecord> stored = readDatabaseCache(symbol).stream()
                .filter(record -> "Angel One SmartAPI".equalsIgnoreCase(record.sourceName()))
                .toList();
        if (!stored.isEmpty()
                && stored.get(stored.size() - 1).tradeDate().isAfter(LocalDate.now().minusDays(40))) {
            angelHistoryCache.put(cacheKey,
                    new CachedAngelHistory(stored, now.plus(ANGEL_HISTORY_CACHE_TTL)));
            return stored;
        }
        try {
            List<PriceDailyRecord> records = angelMarketDataClient.fetchDailyHistory(instrument, symbol);
            if (!records.isEmpty()) {
                writeDatabaseCache(records);
                angelHistoryCache.put(cacheKey,
                        new CachedAngelHistory(records, Instant.now().plus(ANGEL_HISTORY_CACHE_TTL)));
                return records;
            }
        } catch (IOException ex) {
            log.warn("Angel One daily candle lookup failed for {} ({}): {}",
                    instrument.symbol(), ex.getClass().getSimpleName(), ex.getMessage());
        }
        if (!stored.isEmpty()) {
            log.warn("Serving stale Angel One candles for {}.", instrument.symbol());
            return stored;
        }
        return List.of();
    }

    private MarketQuoteResponse toAngelResponse(
            AngelInstrument instrument,
            CompanyRecord company,
            AngelQuote quote,
            List<PriceDailyRecord> history,
            String cacheStatus
    ) {
        BigDecimal changePct = quote.changePct();
        if (changePct == null && quote.previousClose() != null && quote.previousClose().signum() > 0) {
            changePct = quote.latestPrice().subtract(quote.previousClose())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(quote.previousClose(), 2, RoundingMode.HALF_UP);
        }
        List<PricePointDto> priceSeries = history.isEmpty() ? List.of()
                : anomalyAnalysisService.analyze(history, List.of(), false, "Unchecked", Instant.now())
                        .priceSeries();
        CompanyFundamentalsDto fundamentals = "EQUITY".equals(instrument.assetType())
                ? fetchFundamentals(company) : null;
        return new MarketQuoteResponse(
                marketSymbol(instrument),
                instrument.displayName(),
                instrument.exchange(),
                quote.latestPrice(),
                quote.previousClose(),
                changePct,
                quote.volume(),
                quote.tradeDate(),
                "Angel One SmartAPI",
                "LIVE_ANGEL_ONE",
                "https://smartapi.angelone.in/",
                cacheStatus,
                false,
                priceSeries,
                fundamentals,
                instrument.assetType()
        );
    }

    private static CompanyRecord companyFromAngel(AngelInstrument instrument) {
        String symbol = marketSymbol(instrument);
        boolean listedEquity = "EQUITY".equals(instrument.assetType()) || "ETF".equals(instrument.assetType());
        String status = listedEquity ? "YAHOO_LISTING_MATCH" : "YAHOO_NON_EQUITY_MATCH";
        return new CompanyRecord(
                symbol,
                null,
                instrument.displayName(),
                instrument.exchange(),
                status,
                false,
                "Angel One SmartAPI " + instrument.assetType() + " Scrip Master",
                "https://smartapi.angelone.in/",
                null
        );
    }

    private static String marketSymbol(AngelInstrument instrument) {
        return "EQUITY".equals(instrument.assetType()) || "ETF".equals(instrument.assetType())
                ? instrument.companySymbol() : instrument.symbol();
    }

    private CompanyRecord resolveCompany(String query) {
        String cacheKey = normalizeQuery(query);
        CachedCompany cachedCompany = companyResolutionCache.get(cacheKey);
        if (cachedCompany != null && cachedCompany.expiresAt().isAfter(Instant.now())) {
            return cachedCompany.company();
        }

        String resolvedQuery = resolveAlias(query);
        String baseSymbol = resolvedQuery.replaceFirst("(?i)\\.(NS|BO)$", "").toUpperCase(Locale.ROOT);
        boolean explicitBse = resolvedQuery.toUpperCase(Locale.ROOT).endsWith(".BO");
        boolean explicitNse = resolvedQuery.toUpperCase(Locale.ROOT).endsWith(".NS");

        if (baseSymbol.matches("[A-Z0-9_-]{1,32}")) {
            try {
                Optional<CompanyRecord> fromMaster = companyRepository.findBySymbol(baseSymbol);
                if (fromMaster.isPresent()) {
                    CompanyRecord record = fromMaster.get();
                    boolean requestedExchangeMatches = (!explicitBse || "BSE".equalsIgnoreCase(record.exchange()))
                            && (!explicitNse || "NSE".equalsIgnoreCase(record.exchange()));
                    if (requestedExchangeMatches) {
                        cacheCompany(query, record);
                        return record;
                    }
                }
            } catch (DataAccessException ex) {
                log.warn("Company master lookup unavailable for {}: {}", baseSymbol, ex.getMessage());
            }
        }

        List<YahooListing> listings;
        try {
            listings = yahooClient.searchListings(resolvedQuery);
        } catch (IOException ex) {
            log.warn("Yahoo Finance ticker resolution failed for {} ({}): {}",
                    query, ex.getClass().getSimpleName(), ex.getMessage());
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Yahoo Finance ticker resolution was interrupted for {}.", query);
            return null;
        }
        YahooListing listing = chooseListing(resolvedQuery, listings);
        if (listing == null) {
            return null;
        }
        CompanyRecord company = companyFromListing(listing);
        cacheCompany(query, company);
        cacheCompany(resolvedQuery, company);
        cacheCompany(listing.yahooSymbol(), company);
        cacheCompany(listing.symbol(), company);
        cacheCompany(listing.companyName(), company);
        try {
            companyRepository.insertYahooListingIfAbsent(company);
        } catch (DataAccessException ex) {
            log.warn("Could not persist Yahoo listing match for {}: {}", company.symbol(), ex.getMessage());
        }
        return company;
    }

    private static YahooListing chooseListing(String query, List<YahooListing> listings) {
        if (listings == null || listings.isEmpty()) {
            return null;
        }
        String normalizedQuery = query.trim().toUpperCase(Locale.ROOT);
        if (normalizedQuery.endsWith(".NS") || normalizedQuery.endsWith(".BO")) {
            return listings.stream()
                    .filter(listing -> listing.yahooSymbol().equalsIgnoreCase(normalizedQuery))
                    .findFirst()
                    .orElse(null);
        }
        String baseSymbol = normalizedQuery.replaceFirst("(?i)\\.(NS|BO)$", "");
        Optional<YahooListing> exactTicker = listings.stream()
                .filter(listing -> listing.symbol().equalsIgnoreCase(baseSymbol))
                .findFirst();
        if (exactTicker.isPresent()) {
            return exactTicker.get();
        }
        return listings.stream()
                .filter(listing -> "NSE".equals(listing.exchange()))
                .findFirst()
                .orElse(listings.get(0));
    }

    private CompanyRecord companyFromListing(YahooListing listing) {
        String sourceName = "Yahoo Finance " + listing.assetType() + " Symbol Search";
        String status = "EQUITY".equals(listing.assetType()) || "ETF".equals(listing.assetType())
                ? "YAHOO_LISTING_MATCH" : "YAHOO_NON_EQUITY_MATCH";
        return new CompanyRecord(listing.symbol(), null, listing.companyName(), listing.exchange(),
                status, false, sourceName,
                "https://finance.yahoo.com/quote/" + listing.yahooSymbol() + "/", null);
    }

    private static String resolveAlias(String query) {
        return COMPANY_ALIASES.getOrDefault(normalizeQuery(query), query);
    }

    private static String assetType(CompanyRecord company) {
        String sourceName = company.sourceName() == null ? "" : company.sourceName().toUpperCase(Locale.ROOT);
        if (sourceName.contains(" ETF ")) return "ETF";
        if (company.name() != null && company.name().toUpperCase(Locale.ROOT).contains("ETF")) return "ETF";
        if (sourceName.contains(" INDEX ")) return "INDEX";
        if (sourceName.contains(" COMMODITY ")) return "COMMODITY";
        if (company.symbol().startsWith("^")) return "INDEX";
        if (company.symbol().contains("=")) return "COMMODITY";
        return "EQUITY";
    }

    private void cacheCompany(String query, CompanyRecord company) {
        if (query == null || query.isBlank()) {
            return;
        }
        companyResolutionCache.put(normalizeQuery(query),
                new CachedCompany(company, Instant.now().plusSeconds(cacheTtlMinutes * 60L)));
    }

    private List<PriceDailyRecord> readDatabaseCache(String symbol) {
        try {
            return priceRepository.findBySymbolOrderByDateAsc(symbol);
        } catch (DataAccessException ex) {
            log.warn("Market cache unavailable for {}: {}", symbol, ex.getMessage());
            return List.of();
        }
    }

    private Optional<MarketQuoteCacheRecord> readDatabaseQuoteCache(String symbol) {
        try {
            return quoteCacheRepository.findBySymbol(symbol);
        } catch (DataAccessException ex) {
            log.warn("Market quote cache unavailable for {}: {}", symbol, ex.getMessage());
            return Optional.empty();
        }
    }

    private boolean isDatabaseQuoteFresh(MarketQuoteCacheRecord record, Instant now) {
        return record.fetchedAt() != null
                && record.fetchedAt().plusSeconds(cacheTtlMinutes * 60L).isAfter(now);
    }

    private static YahooMarketData toYahooMarketData(
            List<PriceDailyRecord> history,
            MarketQuoteCacheRecord quote
    ) {
        return new YahooMarketData(history, quote.latestPrice(), quote.previousClose(),
                quote.latestVolume(), quote.latestTradeDate());
    }

    private void writeDatabaseCache(List<PriceDailyRecord> records) {
        try {
            records.forEach(priceRepository::upsert);
        } catch (DataAccessException ex) {
            log.warn("Could not persist Yahoo Finance cache: {}", ex.getMessage());
        }
    }

    private void writeDatabaseQuoteCache(
            CompanyRecord company,
            List<PriceDailyRecord> records,
            YahooMarketData marketData
    ) {
        if (records.isEmpty() || marketData.latestPrice() == null) {
            return;
        }
        PriceDailyRecord latest = records.get(records.size() - 1);
        MarketQuoteCacheRecord record = new MarketQuoteCacheRecord(
                company.symbol(),
                marketData.latestPrice(),
                marketData.previousClose(),
                marketData.latestVolume(),
                marketData.latestTradeDate() != null ? marketData.latestTradeDate() : latest.tradeDate(),
                latest.sourceUrl(),
                Instant.now()
        );
        try {
            quoteCacheRepository.upsert(record);
        } catch (DataAccessException ex) {
            log.warn("Could not persist Yahoo quote cache for {}: {}", company.symbol(), ex.getMessage());
        }
    }

    private CachedQuote cachedQuote(CompanyRecord company, List<PriceDailyRecord> records,
                                    String source, String dataSource, Instant now, YahooMarketData marketData) {
        return new CachedQuote(company, List.copyOf(records), source, dataSource,
                now.plusSeconds(cacheTtlMinutes * 60L), marketData);
    }

    private void cacheQuote(CompanyRecord company, List<PriceDailyRecord> records,
                            String source, String dataSource, Instant now, YahooMarketData marketData) {
        CachedQuote quote = cachedQuote(company, records, source, dataSource, now, marketData);
        memoryCache.put(memoryKey(company.symbol(), company.exchange()), quote);
    }

    private MarketQuoteResponse toResponse(
            CompanyRecord company,
            List<PriceDailyRecord> records,
            String source,
            String cacheStatus,
            String dataSource
    ) {
        return toResponse(company, records, source, cacheStatus, dataSource, null);
    }

    private MarketQuoteResponse toResponse(
            CompanyRecord company,
            List<PriceDailyRecord> records,
            String source,
            String cacheStatus,
            String dataSource,
            YahooMarketData marketData
    ) {
        if (records.isEmpty()) {
            return previewFallback(company.symbol(), company.name(), company.symbol(), company.exchange(),
                    assetType(company));
        }

        PriceDailyRecord latest = records.get(records.size() - 1);
        BigDecimal latestPrice = marketData != null && marketData.latestPrice() != null
                ? marketData.latestPrice() : latest.close();
        BigDecimal previousClose = marketData != null && marketData.previousClose() != null
                ? marketData.previousClose()
                : records.size() > 1 ? records.get(records.size() - 2).close() : null;
        BigDecimal changePct = previousClose != null && previousClose.signum() > 0
                ? latestPrice.subtract(previousClose)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(previousClose, 2, RoundingMode.HALF_UP)
                : null;
        MarketActivityResult analysis = anomalyAnalysisService.analyze(
                records, List.of(), false, "Unchecked", Instant.now());

        return new MarketQuoteResponse(
                company.symbol(),
                company.name(),
                company.exchange(),
                latestPrice,
                previousClose,
                changePct,
                marketData != null ? marketData.latestVolume() : latest.volume(),
                marketData != null ? marketData.latestTradeDate() : latest.tradeDate(),
                source,
                dataSource,
                latest.sourceUrl(),
                cacheStatus,
                records.stream().anyMatch(PriceDailyRecord::synthetic),
                analysis.priceSeries(),
                "LIVE_YAHOO".equals(dataSource) && !company.synthetic()
                        && "EQUITY".equals(assetType(company)) ? fetchFundamentals(company) : null,
                assetType(company)
        );
    }

    private CompanyFundamentalsDto fetchFundamentals(CompanyRecord company) {
        String key = memoryKey(company.symbol(), company.exchange());
        Instant now = Instant.now();
        CachedFundamentals cached = fundamentalsCache.get(key);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.fundamentals();
        }

        try {
            Optional<FundamentalsRecord> persisted = fundamentalsRepository.findBySymbolAndPeriod(
                    company.symbol(), YAHOO_FUNDAMENTALS_PERIOD);
            if (persisted.isPresent() && isFreshYahooFundamentals(persisted.get(), now)) {
                CompanyFundamentalsDto fundamentals = toFundamentalsDto(persisted.get());
                fundamentalsCache.put(key, new CachedFundamentals(fundamentals, now.plus(FUNDAMENTALS_CACHE_TTL)));
                return fundamentals;
            }
        } catch (DataAccessException ex) {
            log.warn("Yahoo fundamentals cache lookup unavailable for {}: {}", company.symbol(), ex.getMessage());
        }

        CompanyFundamentalsDto fundamentals;
        boolean liveResponse = false;
        try {
            YahooFundamentals result = yahooClient.fetchFundamentals(company);
            fundamentals = result == null
                    ? new CompanyFundamentalsDto(null, null, null, null, null)
                    : new CompanyFundamentalsDto(result.marketCap(), result.peRatio(), result.pbRatio(),
                            result.roePct(), result.debtToEquity());
            if (result != null) {
                liveResponse = true;
                persistFundamentals(company, result);
            }
        } catch (IOException ex) {
            log.warn("Yahoo Finance fundamentals unavailable for {} ({}); displaying N/A: {}",
                    company.symbol(), ex.getClass().getSimpleName(), ex.getMessage());
            fundamentals = new CompanyFundamentalsDto(null, null, null, null, null);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Yahoo Finance fundamentals lookup was interrupted for {}; displaying N/A.", company.symbol());
            fundamentals = new CompanyFundamentalsDto(null, null, null, null, null);
        }
        Duration ttl = liveResponse ? FUNDAMENTALS_CACHE_TTL : Duration.ofMinutes(cacheTtlMinutes);
        fundamentalsCache.put(key, new CachedFundamentals(fundamentals, Instant.now().plus(ttl)));
        return fundamentals;
    }

    private boolean isFreshYahooFundamentals(FundamentalsRecord record, Instant now) {
        return !record.synthetic()
                && "Yahoo Finance".equalsIgnoreCase(record.sourceName())
                && record.fetchedAt() != null
                && record.fetchedAt().plus(FUNDAMENTALS_CACHE_TTL).isAfter(now);
    }

    private static CompanyFundamentalsDto toFundamentalsDto(FundamentalsRecord record) {
        BigDecimal marketCap = record.marketCapCr() == null ? null : record.marketCapCr().multiply(CRORE);
        return new CompanyFundamentalsDto(
                marketCap,
                record.peRatio(),
                record.pbRatio(),
                record.roePct(),
                record.debtToEquity()
        );
    }

    private void persistFundamentals(CompanyRecord company, YahooFundamentals fundamentals) {
        BigDecimal marketCapCr = fundamentals.marketCap() == null ? null
                : fundamentals.marketCap().divide(CRORE, 2, RoundingMode.HALF_UP);
        String yahooSymbol = company.symbol() + ("BSE".equalsIgnoreCase(company.exchange()) ? ".BO" : ".NS");
        FundamentalsRecord record = new FundamentalsRecord(
                company.symbol(),
                YAHOO_FUNDAMENTALS_PERIOD,
                marketCapCr,
                fundamentals.peRatio(),
                fundamentals.pbRatio(),
                fundamentals.debtToEquity(),
                fundamentals.roePct(),
                null,
                null,
                "Yahoo Finance",
                "https://finance.yahoo.com/quote/" + yahooSymbol + "/",
                false,
                Instant.now()
        );
        try {
            fundamentalsRepository.upsert(record);
        } catch (DataAccessException ex) {
            log.warn("Could not persist Yahoo fundamentals cache for {}: {}", company.symbol(), ex.getMessage());
        }
    }

    private static MarketQuoteResponse previewFallback(
            String requestedSymbol,
            String companyName,
            String symbol,
            String exchange
    ) {
        return previewFallback(requestedSymbol, companyName, symbol, exchange, "EQUITY");
    }

    private static MarketQuoteResponse previewFallback(
            String requestedSymbol,
            String companyName,
            String symbol,
            String exchange,
            String assetType
    ) {
        return new MarketQuoteResponse(
                symbol != null ? symbol : requestedSymbol,
                companyName,
                exchange,
                null,
                null,
                null,
                0L,
                null,
                "Preview data unavailable",
                "PREVIEW_FALLBACK",
                null,
                "MISS",
                true,
                List.of(),
                null,
                assetType
        );
    }

    private static String normalizeQuery(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static String memoryKey(String symbol, String exchange) {
        return symbol + ":" + exchange.toUpperCase(Locale.ROOT);
    }

    private record CachedQuote(
            CompanyRecord company,
            List<PriceDailyRecord> records,
            String source,
            String dataSource,
            Instant expiresAt,
            YahooMarketData marketData
    ) {}

    private record CachedCompany(CompanyRecord company, Instant expiresAt) {}

    private record CachedFundamentals(CompanyFundamentalsDto fundamentals, Instant expiresAt) {}

    private record CachedAngelQuote(AngelQuote quote, List<PriceDailyRecord> history, Instant expiresAt) {}

    private record CachedAngelHistory(List<PriceDailyRecord> records, Instant expiresAt) {}
}
