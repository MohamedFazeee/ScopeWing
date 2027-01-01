package com.scopewing.service;

import com.scopewing.client.AngelOneMarketDataClient;
import com.scopewing.client.AngelOneMarketDataClient.AngelQuote;
import com.scopewing.dto.CompanySearchResultDto;
import com.scopewing.dto.MarketCandleDto;
import com.scopewing.dto.MarketChartResponse;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class MarketDataService {

    private static final Logger log = LoggerFactory.getLogger(MarketDataService.class);
    private static final Duration QUOTE_CACHE_TTL = Duration.ofSeconds(5);
    private static final Duration HISTORY_CACHE_TTL = Duration.ofHours(1);
    private static final Duration CHART_HISTORY_CACHE_TTL = Duration.ofMinutes(1);
    private static final ZoneId INDIA_ZONE = ZoneId.of("Asia/Kolkata");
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
    private final ConcurrentMap<String, CachedChartHistory> chartHistoryCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, MarketCandleDto> activeChartCandles = new ConcurrentHashMap<>();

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

    public Map<String, BigDecimal> getLivePrices(List<String> symbols) {
        if (symbols == null || symbols.isEmpty() || angelAuthService == null
                || !angelAuthService.isConfigured() || angelScripService == null || angelMarketDataClient == null) {
            return Map.of();
        }
        try {
            Map<String, AngelInstrument> instruments = angelScripService.findAllBySymbols(symbols);
            Map<String, AngelQuote> quotes = angelMarketDataClient.fetchQuotes(
                    List.copyOf(instruments.values()));
            Map<String, BigDecimal> prices = new java.util.HashMap<>();
            instruments.forEach((symbol, instrument) -> {
                AngelQuote quote = quotes.get(instrument.exchange() + ":" + instrument.token());
                if (quote != null && quote.latestPrice() != null) {
                    prices.put(symbol, quote.latestPrice());
                }
            });
            return Map.copyOf(prices);
        } catch (IOException ex) {
            log.warn("Batch live screener price lookup failed ({}).", ex.getClass().getSimpleName());
            return Map.of();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Batch live screener price lookup was interrupted.");
            return Map.of();
        } catch (ResponseStatusException ex) {
            log.warn("Batch live screener prices are unavailable: {}.", ex.getReason());
            return Map.of();
        }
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

    public MarketChartResponse getChart(String rawSymbol, String rawTimeframe) {
        return getChart(rawSymbol, rawTimeframe, false);
    }

    public MarketChartResponse getChart(String rawSymbol, String rawTimeframe, boolean latestOnly) {
        String query = rawSymbol == null ? "" : rawSymbol.trim();
        if (query.isEmpty() || query.length() > 100
                || !query.matches("[A-Za-z0-9^=][A-Za-z0-9^= .&'()._-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid company name or ticker symbol.");
        }
        ChartTimeframe timeframe = ChartTimeframe.from(rawTimeframe)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Timeframe must be 1m, 5m, 15m, 1H, 1D, 1W, or 1Y."));
        requireConfigured();

        try {
            AngelInstrument instrument = angelScripService.find(resolveAlias(query))
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND, "No matching live market listing was found."));
            MarketQuoteResponse quote = getAngelQuote(instrument);
            String cacheKey = instrument.exchange() + ":" + instrument.token() + ":" + timeframe.name();
            Instant now = Instant.now();
            CachedChartHistory cached = chartHistoryCache.get(cacheKey);
            List<MarketCandleDto> candles;
            MarketCandleDto active = latestOnly ? activeChartCandles.get(cacheKey) : null;
            if (active != null) {
                candles = List.of(active);
            } else if (cached != null && cached.expiresAt().isAfter(now)) {
                candles = cached.candles();
            } else {
                LocalDateTime localNow = LocalDateTime.now(INDIA_ZONE);
                LocalDateTime from = localNow.minusDays(timeframe.lookbackDays());
                candles = angelMarketDataClient.fetchCandles(
                        instrument, timeframe.angelInterval(), from, localNow);
                chartHistoryCache.put(cacheKey,
                        new CachedChartHistory(candles, Instant.now().plus(CHART_HISTORY_CACHE_TTL)));
            }
            List<MarketCandleDto> updated = updateActiveCandle(candles, quote, timeframe, cacheKey);
            if (latestOnly && !updated.isEmpty()) updated = List.of(updated.get(updated.size() - 1));
            return new MarketChartResponse(instrument.symbol(), timeframe.label(),
                    timeframe.angelInterval(), quote.latestPrice(), quote.previousClose(),
                    quote.changePct(), updated);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (IOException ex) {
            log.warn("Live chart lookup failed for {} ({}): {}",
                    query, ex.getClass().getSimpleName(), ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Live market chart is temporarily unavailable.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Live chart lookup was interrupted for {}.", query);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Live market chart is temporarily unavailable.");
        }
    }

    private List<MarketCandleDto> updateActiveCandle(
            List<MarketCandleDto> source,
            MarketQuoteResponse quote,
            ChartTimeframe timeframe,
            String cacheKey
    ) {
        if (quote.latestPrice() == null) return source;
        List<MarketCandleDto> candles = new java.util.ArrayList<>(source);
        LocalDateTime localNow = LocalDateTime.now(INDIA_ZONE);
        int minuteOfDay = localNow.getHour() * 60 + localNow.getMinute();
        if (localNow.getDayOfWeek().getValue() > 5 || minuteOfDay < 555 || minuteOfDay >= 930) {
            return source;
        }
        long bucketTime = timeframe.bucketStart(localNow);
        int currentIndex = -1;
        if (!candles.isEmpty()) {
            MarketCandleDto last = candles.get(candles.size() - 1);
            boolean daily = timeframe.angelInterval().equals("ONE_DAY");
            boolean sameBucket = daily
                    ? Instant.ofEpochSecond(last.time()).atZone(INDIA_ZONE).toLocalDate().equals(localNow.toLocalDate())
                    : last.time() == bucketTime;
            if (sameBucket) currentIndex = candles.size() - 1;
        }

        BigDecimal price = quote.latestPrice();
        MarketCandleDto priorLive = activeChartCandles.get(cacheKey);
        boolean priorMatchesBucket = priorLive != null && (timeframe.angelInterval().equals("ONE_DAY")
                ? Instant.ofEpochSecond(priorLive.time()).atZone(INDIA_ZONE).toLocalDate().equals(localNow.toLocalDate())
                : priorLive.time() == bucketTime);
        if (currentIndex >= 0) {
            MarketCandleDto last = candles.get(currentIndex);
            if (priorMatchesBucket) {
                last = new MarketCandleDto(last.time(), last.open(),
                        last.high().max(priorLive.high()), last.low().min(priorLive.low()),
                        priorLive.close(), Math.max(last.volume(), priorLive.volume()));
            }
            candles.set(currentIndex, new MarketCandleDto(last.time(), last.open(),
                    last.high().max(price), last.low().min(price), price, last.volume()));
        } else {
            long time = timeframe.angelInterval().equals("ONE_DAY")
                    ? localNow.toLocalDate().atTime(9, 15).atZone(INDIA_ZONE).toEpochSecond()
                    : bucketTime;
            boolean daily = timeframe.angelInterval().equals("ONE_DAY");
            BigDecimal open = priorMatchesBucket ? priorLive.open()
                    : daily && quote.open() != null ? quote.open() : price;
            MarketCandleDto current = new MarketCandleDto(time, open,
                    (priorMatchesBucket ? priorLive.high() : open).max(price),
                    (priorMatchesBucket ? priorLive.low() : open).min(price),
                    price, priorMatchesBucket ? Math.max(priorLive.volume(), quote.latestVolume()) : quote.latestVolume());
            if (!candles.isEmpty() && candles.get(candles.size() - 1).time() >= time) {
                candles.set(candles.size() - 1, current);
            } else {
                candles.add(current);
            }
        }
        if (!candles.isEmpty()) activeChartCandles.put(cacheKey, candles.get(candles.size() - 1));
        return List.copyOf(candles);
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

    private record CachedChartHistory(List<MarketCandleDto> candles, Instant expiresAt) {}

    private enum ChartTimeframe {
        ONE_MINUTE("1m", "ONE_MINUTE", 1, 7),
        FIVE_MINUTES("5m", "FIVE_MINUTE", 5, 7),
        FIFTEEN_MINUTES("15m", "FIFTEEN_MINUTE", 15, 7),
        ONE_HOUR("1H", "ONE_HOUR", 60, 30),
        ONE_DAY("1D", "ONE_DAY", 1440, 1),
        ONE_WEEK("1W", "ONE_DAY", 1440, 7),
        ONE_YEAR("1Y", "ONE_DAY", 1440, 365);

        private final String label;
        private final String angelInterval;
        private final int bucketMinutes;
        private final int lookbackDays;

        ChartTimeframe(String label, String angelInterval, int bucketMinutes, int lookbackDays) {
            this.label = label;
            this.angelInterval = angelInterval;
            this.bucketMinutes = bucketMinutes;
            this.lookbackDays = lookbackDays;
        }

        static Optional<ChartTimeframe> from(String value) {
            if (value == null) return Optional.empty();
            for (ChartTimeframe timeframe : values()) {
                if (timeframe.label.equalsIgnoreCase(value.trim())) return Optional.of(timeframe);
            }
            return Optional.empty();
        }

        String label() { return label; }
        String angelInterval() { return angelInterval; }
        int lookbackDays() { return lookbackDays; }

        long bucketStart(LocalDateTime localNow) {
            if (bucketMinutes >= 1440) {
                return localNow.toLocalDate().atStartOfDay(INDIA_ZONE).toEpochSecond();
            }
            int minuteOfDay = localNow.getHour() * 60 + localNow.getMinute();
            int sessionOffset = Math.max(0, minuteOfDay - 555);
            int startMinute = minuteOfDay < 555
                    ? 555
                    : 555 + sessionOffset / bucketMinutes * bucketMinutes;
            return localNow.toLocalDate().atStartOfDay(INDIA_ZONE).plusMinutes(startMinute)
                    .toEpochSecond();
        }
    }
}
