package com.scopewing.service;

import com.scopewing.client.AngelOneMarketDataClient;
import com.scopewing.client.AngelOneMarketDataClient.AngelQuote;
import com.scopewing.dto.CompanySearchResultDto;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.PricePointDto;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.PriceDailyRepository;
import com.scopewing.service.AngelOneScripService.AngelInstrument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class MarketDataService {

    private static final Logger log = LoggerFactory.getLogger(MarketDataService.class);
    private static final Duration QUOTE_CACHE_TTL = Duration.ofSeconds(20);
    private static final Duration HISTORY_CACHE_TTL = Duration.ofHours(1);
    private static final Map<String, String> COMPANY_ALIASES = Map.of(
            "zomato", "ETERNAL-EQ",
            "zomato limited", "ETERNAL-EQ"
    );

    private final CompanyRepository companyRepository;
    private final PriceDailyRepository priceRepository;
    private final AngelOneAuthService angelAuthService;
    private final AngelOneScripService angelScripService;
    private final AngelOneMarketDataClient angelMarketDataClient;
    private final AnomalyAnalysisService anomalyAnalysisService;
    private final ConcurrentMap<String, CachedAngelQuote> quoteCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CachedAngelHistory> historyCache = new ConcurrentHashMap<>();

    public MarketDataService(
            CompanyRepository companyRepository,
            PriceDailyRepository priceRepository,
            AngelOneAuthService angelAuthService,
            AngelOneScripService angelScripService,
            AngelOneMarketDataClient angelMarketDataClient,
            AnomalyAnalysisService anomalyAnalysisService
    ) {
        this.companyRepository = companyRepository;
        this.priceRepository = priceRepository;
        this.angelAuthService = angelAuthService;
        this.angelScripService = angelScripService;
        this.angelMarketDataClient = angelMarketDataClient;
        this.anomalyAnalysisService = anomalyAnalysisService;
    }

    public MarketQuoteResponse getQuote(String rawSymbol) {
        String query = rawSymbol == null ? "" : rawSymbol.trim();
        if (query.isEmpty() || query.length() > 100
                || !query.matches("[A-Za-z0-9^=][A-Za-z0-9^= .&'()._-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid company name or ticker symbol.");
        }
        requireConfigured();

        try {
            AngelInstrument instrument = angelScripService.find(resolveAlias(query))
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "No matching live market listing was found."));
            return getAngelQuote(instrument);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            log.warn("Live instrument or quote lookup failed for {} ({}): {}",
                    query, ex.getClass().getSimpleName(), ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Live market data is temporarily unavailable.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Live instrument or quote lookup was interrupted for {}.", query);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Live market data is temporarily unavailable.");
        }
    }

    public List<CompanySearchResultDto> searchCompanies(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.length() < 2 || query.length() > 100
                || !query.matches("[A-Za-z0-9^=][A-Za-z0-9^= .&'()._-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter at least two valid search characters.");
        }
        if (angelScripService == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Company search is not configured.");
        }

        try {
            return angelScripService.search(resolveAlias(query)).stream()
                    .map(instrument -> new CompanySearchResultDto(
                            instrument.symbol(), instrument.displayName(), instrument.exchange(),
                            instrument.assetType()))
                    .toList();
        } catch (IOException ex) {
            log.warn("Live instrument search failed for {} ({}): {}", query,
                    ex.getClass().getSimpleName(), ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Company search is temporarily unavailable.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Live instrument search was interrupted for {}.", query);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Company search is temporarily unavailable.");
        }
    }

    private void requireConfigured() {
        if (angelAuthService == null || !angelAuthService.isConfigured()
                || angelScripService == null || angelMarketDataClient == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Live market data is not configured.");
        }
    }

    private MarketQuoteResponse getAngelQuote(AngelInstrument instrument)
            throws IOException, InterruptedException {
        String cacheKey = instrument.exchange() + ":" + instrument.token();
        Instant now = Instant.now();
        CachedAngelQuote cached = quoteCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return toAngelResponse(instrument, cached.quote(), cached.history(), "HIT");
        }

        AngelQuote quote = angelMarketDataClient.fetchQuote(instrument);
        String storageSymbol = marketSymbol(instrument);
        List<PriceDailyRecord> history = loadAngelHistory(instrument, storageSymbol);
        quoteCache.put(cacheKey, new CachedAngelQuote(
                quote, history, Instant.now().plus(QUOTE_CACHE_TTL)));

        CompanyRecord company = companyFromAngel(instrument);
        try {
            companyRepository.insertListingIfAbsent(company);
        } catch (DataAccessException ex) {
            log.warn("Could not store live listing {} in the company master: {}",
                    instrument.symbol(), ex.getMessage());
        }
        return toAngelResponse(instrument, quote, history, "MISS");
    }

    private List<PriceDailyRecord> loadAngelHistory(AngelInstrument instrument, String symbol)
            throws InterruptedException {
        String cacheKey = instrument.exchange() + ":" + instrument.token();
        Instant now = Instant.now();
        CachedAngelHistory cached = historyCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(now)) {
            return cached.records();
        }

        List<PriceDailyRecord> stored = readAngelHistory(symbol);
        if (!stored.isEmpty()
                && stored.get(stored.size() - 1).tradeDate().isAfter(LocalDate.now().minusDays(40))) {
            historyCache.put(cacheKey, new CachedAngelHistory(stored, now.plus(HISTORY_CACHE_TTL)));
            return stored;
        }
        try {
            List<PriceDailyRecord> records = angelMarketDataClient.fetchDailyHistory(instrument, symbol);
            if (!records.isEmpty()) {
                writeHistory(records);
                historyCache.put(cacheKey,
                        new CachedAngelHistory(records, Instant.now().plus(HISTORY_CACHE_TTL)));
                return records;
            }
        } catch (IOException ex) {
            log.warn("Live daily candle lookup failed for {} ({}): {}",
                    instrument.symbol(), ex.getClass().getSimpleName(), ex.getMessage());
        }
        if (!stored.isEmpty()) {
            log.warn("Using cached historical candles for {}.", instrument.symbol());
            return stored;
        }
        return List.of();
    }

    private List<PriceDailyRecord> readAngelHistory(String symbol) {
        try {
            return priceRepository.findBySymbolOrderByDateAsc(symbol).stream()
                    .filter(record -> !record.synthetic())
                    .filter(record -> "Live Market Data".equalsIgnoreCase(record.sourceName()))
                    .toList();
        } catch (DataAccessException ex) {
            log.warn("Market history cache unavailable for {}: {}", symbol, ex.getMessage());
            return List.of();
        }
    }

    private void writeHistory(List<PriceDailyRecord> records) {
        try {
            records.forEach(priceRepository::upsert);
        } catch (RuntimeException ex) {
            log.warn("Could not persist live candle cache: {}", ex.getMessage());
        }
    }

    private MarketQuoteResponse toAngelResponse(
            AngelInstrument instrument,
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
        return new MarketQuoteResponse(
                instrument.symbol(),
                instrument.displayName(),
                instrument.exchange(),
                quote.latestPrice(),
                quote.previousClose(),
                changePct,
                quote.volume(),
                quote.tradeDate(),
                "Live Market Data",
                "LIVE_ANGEL_ONE",
                null,
                cacheStatus,
                false,
                priceSeries,
                null,
                instrument.assetType(),
                quote.open(),
                quote.dayHigh(),
                quote.dayLow()
        );
    }

    private static CompanyRecord companyFromAngel(AngelInstrument instrument) {
        String symbol = marketSymbol(instrument);
        return new CompanyRecord(
                symbol,
                null,
                instrument.displayName(),
                instrument.exchange(),
                "ANGEL_LISTING_MATCH",
                false,
                "Live Market Data",
                null,
                Instant.now()
        );
    }

    private static String marketSymbol(AngelInstrument instrument) {
        return "EQUITY".equals(instrument.assetType()) || "ETF".equals(instrument.assetType())
                ? instrument.companySymbol() : instrument.symbol();
    }

    private static String resolveAlias(String query) {
        return COMPANY_ALIASES.getOrDefault(normalizeQuery(query), query);
    }

    private static String normalizeQuery(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private record CachedAngelQuote(AngelQuote quote, List<PriceDailyRecord> history, Instant expiresAt) {}

    private record CachedAngelHistory(List<PriceDailyRecord> records, Instant expiresAt) {}
}
