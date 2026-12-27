package com.scopewing.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.PriceDailyRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class YahooFinanceClient {

    private static final Logger log = LoggerFactory.getLogger(YahooFinanceClient.class);
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final String JSON_ACCEPT = "application/json, */*;q=0.9";
    private static final Duration SEARCH_CACHE_TTL = Duration.ofMinutes(3);
    private static final Duration SESSION_TTL = Duration.ofMinutes(15);
    private static final String QUOTE_SUMMARY_MODULES = "summaryDetail,defaultKeyStatistics,financialData";

    private final AllowlistedHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ConcurrentMap<String, CachedSearch> searchCache = new ConcurrentHashMap<>();
    private volatile YahooSession yahooSession;

    public YahooFinanceClient(AllowlistedHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public List<YahooListing> searchListings(String query) throws IOException, InterruptedException {
        String normalizedQuery = query == null ? "" : query.trim();
        if (normalizedQuery.length() < 2 || normalizedQuery.length() > 100) {
            return List.of();
        }
        String cacheKey = normalizedQuery.toLowerCase(Locale.ROOT);
        CachedSearch cached = searchCache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.listings();
        }

        String encodedQuery = URLEncoder.encode(normalizedQuery, StandardCharsets.UTF_8);
        URI uri = URI.create("https://query1.finance.yahoo.com/v1/finance/search?q=" + encodedQuery
                + "&quotesCount=10&newsCount=0");
        JsonNode root = getJson(uri, "company search");
        Map<String, YahooListing> uniqueListings = new LinkedHashMap<>();
        JsonNode quotes = root.path("quotes");
        for (JsonNode quote : quotes) {
            String symbol = quote.path("symbol").asText("").toUpperCase(Locale.ROOT);
            String quoteType = quote.path("quoteType").asText("").toUpperCase(Locale.ROOT);
            String assetType = assetType(quoteType, quote);
            if (assetType == null || !isSupportedSymbol(symbol, assetType)) {
                continue;
            }
            String exchange = listingExchange(symbol, assetType, quote);
            String name = quote.path("longname").asText("");
            if (name.isBlank()) {
                name = quote.path("shortname").asText(symbol);
            }
            String baseSymbol = isExchangeListed(symbol) ? symbol.substring(0, symbol.length() - 3) : symbol;
            uniqueListings.putIfAbsent(symbol, new YahooListing(symbol, baseSymbol, name, exchange, assetType));
            if (uniqueListings.size() == 10) {
                break;
            }
        }
        boolean explicitTicker = normalizedQuery.toUpperCase(Locale.ROOT).endsWith(".NS")
                || normalizedQuery.toUpperCase(Locale.ROOT).endsWith(".BO");
        boolean hasExactTicker = uniqueListings.containsKey(normalizedQuery.toUpperCase(Locale.ROOT));
        if (uniqueListings.isEmpty() || (explicitTicker && !hasExactTicker)) {
            YahooListing directMatch = resolveDirectTicker(normalizedQuery);
            if (directMatch != null) {
                uniqueListings.putIfAbsent(directMatch.yahooSymbol(), directMatch);
            }
        }
        List<YahooListing> listings = List.copyOf(uniqueListings.values());
        searchCache.put(cacheKey, new CachedSearch(listings, Instant.now().plus(SEARCH_CACHE_TTL)));
        return listings;
    }

    public List<PriceDailyRecord> fetchDailyHistory(CompanyRecord company) throws IOException, InterruptedException {
        return fetchMarketData(company).history();
    }

    public YahooMarketData fetchMarketData(CompanyRecord company) throws IOException, InterruptedException {
        String yahooSymbol = toYahooSymbol(company);
        String encodedSymbol = URLEncoder.encode(yahooSymbol, StandardCharsets.UTF_8);
        URI uri = URI.create("https://query1.finance.yahoo.com/v8/finance/chart/"
                + encodedSymbol + "?range=1mo&interval=1d");
        JsonNode root = getJson(uri, "chart for " + yahooSymbol);
        JsonNode result = root.path("chart").path("result").path(0);
        if (result.isMissingNode()) {
            String description = root.path("chart").path("error").path("description").asText("No chart data returned.");
            throw new IOException("Yahoo Finance did not return market history: " + description);
        }

        JsonNode timestamps = result.path("timestamp");
        JsonNode quote = result.path("indicators").path("quote").path(0);
        JsonNode opens = quote.path("open");
        JsonNode highs = quote.path("high");
        JsonNode lows = quote.path("low");
        JsonNode closes = quote.path("close");
        JsonNode volumes = quote.path("volume");
        JsonNode meta = result.path("meta");
        ZoneId marketZone = marketZone(meta.path("exchangeTimezoneName").asText("Asia/Kolkata"));
        String sourceUrl = "https://finance.yahoo.com/quote/" + yahooSymbol + "/";
        List<PriceDailyRecord> records = new ArrayList<>();

        for (int i = 0; i < timestamps.size(); i++) {
            BigDecimal open = decimalAt(opens, i);
            BigDecimal high = decimalAt(highs, i);
            BigDecimal low = decimalAt(lows, i);
            BigDecimal close = decimalAt(closes, i);
            if (open == null || high == null || low == null || close == null) {
                continue;
            }
            long volume = volumes.path(i).asLong(0L);
            LocalDate tradeDate;
            try {
                tradeDate = Instant.ofEpochSecond(timestamps.path(i).asLong()).atZone(marketZone).toLocalDate();
            } catch (DateTimeException ex) {
                throw new IOException("Yahoo Finance returned an invalid market timestamp.", ex);
            }
            records.add(new PriceDailyRecord(
                    company.symbol(), tradeDate, open, high, low, close, volume,
                    false, "Yahoo Finance", sourceUrl
            ));
        }
        if (records.isEmpty()) {
            throw new IOException("Yahoo Finance returned no complete daily price records.");
        }
        PriceDailyRecord lastBar = records.get(records.size() - 1);
        BigDecimal latestPrice = decimal(meta.path("regularMarketPrice"));
        BigDecimal previousClose = decimal(meta.path("chartPreviousClose"));
        if (previousClose == null) {
            previousClose = decimal(meta.path("previousClose"));
        }
        if (previousClose == null && records.size() > 1) {
            previousClose = records.get(records.size() - 2).close();
        }
        long latestVolume = meta.path("regularMarketVolume").isNumber()
                ? meta.path("regularMarketVolume").asLong() : lastBar.volume();
        LocalDate tradeDate = lastBar.tradeDate();
        if (meta.path("regularMarketTime").isNumber()) {
            try {
                tradeDate = Instant.ofEpochSecond(meta.path("regularMarketTime").asLong())
                        .atZone(marketZone).toLocalDate();
            } catch (DateTimeException ignored) {
                tradeDate = lastBar.tradeDate();
            }
        }
        return new YahooMarketData(List.copyOf(records),
                latestPrice != null ? latestPrice : lastBar.close(),
                previousClose,
                latestVolume,
                tradeDate);
    }

    public YahooFundamentals fetchFundamentals(CompanyRecord company) throws IOException, InterruptedException {
        YahooSession session = getYahooSession();
        AllowlistedHttpClient.HttpResponseData response = fetchQuoteSummary(company, session);
        if (isAuthenticationFailure(response)) {
            synchronized (this) {
                if (yahooSession == session) {
                    yahooSession = null;
                }
            }
            session = getYahooSession();
            response = fetchQuoteSummary(company, session);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300 || isAuthenticationFailure(response)) {
            String reason = isAuthenticationFailure(response) ? " (cookie or crumb rejected)" : "";
            throw new IOException("Yahoo Finance quote summary returned HTTP " + response.statusCode() + reason + ".");
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode quoteSummary = root.path("quoteSummary");
        JsonNode error = quoteSummary.path("error");
        if (!error.isMissingNode() && !error.isNull()) {
            throw new IOException("Yahoo Finance quote summary failed: "
                    + error.path("description").asText("Upstream returned an error."));
        }
        JsonNode result = quoteSummary.path("result").path(0);
        if (result.isMissingNode()) {
            throw new IOException("Yahoo Finance returned no company fundamentals.");
        }

        JsonNode summaryDetail = result.path("summaryDetail");
        JsonNode statistics = result.path("defaultKeyStatistics");
        JsonNode financialData = result.path("financialData");
        BigDecimal marketCap = value(summaryDetail, "marketCap");
        if (marketCap == null) {
            marketCap = value(result.path("price"), "marketCap");
        }
        BigDecimal peRatio = value(summaryDetail, "trailingPE");
        if (peRatio == null) {
            peRatio = value(statistics, "trailingPE");
        }
        BigDecimal pbRatio = value(statistics, "priceToBook");
        BigDecimal roe = value(financialData, "returnOnEquity");
        BigDecimal debtToEquityPercent = value(financialData, "debtToEquity");
        BigDecimal debtToEquity = debtToEquityPercent == null ? null
                : debtToEquityPercent.divide(BigDecimal.valueOf(100), 6, java.math.RoundingMode.HALF_UP);

        return new YahooFundamentals(marketCap, peRatio, pbRatio,
                roe == null ? null : roe.multiply(BigDecimal.valueOf(100)), debtToEquity);
    }

    private AllowlistedHttpClient.HttpResponseData fetchQuoteSummary(CompanyRecord company, YahooSession session)
            throws IOException, InterruptedException {
        String symbol = URLEncoder.encode(toYahooSymbol(company), StandardCharsets.UTF_8);
        String modules = URLEncoder.encode(QUOTE_SUMMARY_MODULES, StandardCharsets.UTF_8);
        String crumb = URLEncoder.encode(session.crumb(), StandardCharsets.UTF_8);
        URI uri = URI.create("https://query1.finance.yahoo.com/v10/finance/quoteSummary/" + symbol
                + "?modules=" + modules + "&crumb=" + crumb);
        AllowlistedHttpClient.HttpResponseData response;
        try {
            response = httpClient.getResponse(uri, USER_AGENT, session.cookies(), JSON_ACCEPT);
        } catch (IOException ex) {
            log.warn("Yahoo Finance quote summary request for {} failed ({}): {}",
                    symbol, ex.getClass().getSimpleName(), ex.getMessage());
            throw ex;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300 || isAuthenticationFailure(response)) {
            String reason = isAuthenticationFailure(response) ? " (cookie or crumb rejected)" : "";
            log.warn("Yahoo Finance quote summary request for {} returned HTTP {}{}.",
                    symbol, response.statusCode(), reason);
        }
        return response;
    }

    private synchronized YahooSession getYahooSession() throws IOException, InterruptedException {
        if (yahooSession != null && yahooSession.expiresAt().isAfter(Instant.now())) {
            return yahooSession;
        }

        Map<String, String> cookies = new LinkedHashMap<>();
        AllowlistedHttpClient.HttpResponseData cookieResponse = httpClient.getResponse(
                URI.create("https://fc.yahoo.com"), USER_AGENT, List.of());
        int cookieStatus = cookieResponse.statusCode();
        if (cookieStatus == 401 || cookieStatus == 403 || cookieStatus == 429 || cookieStatus >= 500) {
            log.warn("Yahoo Finance cookie bootstrap returned HTTP {}.", cookieStatus);
            throw new IOException("Yahoo Finance cookie bootstrap returned HTTP " + cookieStatus + ".");
        }
        collectCookies(cookieResponse.setCookieHeaders(), cookies);

        AllowlistedHttpClient.HttpResponseData crumbResponse = httpClient.getResponse(
                URI.create("https://query1.finance.yahoo.com/v1/test/getcrumb"),
                USER_AGENT, List.copyOf(cookies.values()), "text/plain, */*;q=0.9");
        collectCookies(crumbResponse.setCookieHeaders(), cookies);
        String crumb = crumbResponse.body() == null ? "" : crumbResponse.body().trim();
        if (crumbResponse.statusCode() < 200 || crumbResponse.statusCode() >= 300
                || crumb.isBlank() || crumb.startsWith("{")) {
            log.warn("Yahoo Finance crumb endpoint returned HTTP {} or an invalid crumb.",
                    crumbResponse.statusCode());
            throw new IOException("Yahoo Finance crumb endpoint returned HTTP "
                    + crumbResponse.statusCode() + " or an invalid crumb.");
        }

        yahooSession = new YahooSession(crumb, List.copyOf(cookies.values()), Instant.now().plus(SESSION_TTL));
        return yahooSession;
    }

    private YahooListing resolveDirectTicker(String query) throws IOException, InterruptedException {
        String normalized = query.toUpperCase(Locale.ROOT);
        List<String> candidates;
        if (normalized.endsWith(".NS") || normalized.endsWith(".BO")) {
            candidates = List.of(normalized);
        } else if (normalized.matches("[A-Z0-9_-]{1,32}")) {
            candidates = List.of(normalized + ".NS", normalized + ".BO");
        } else {
            return null;
        }

        for (String candidate : candidates) {
            String encodedSymbol = URLEncoder.encode(candidate, StandardCharsets.UTF_8);
            URI uri = URI.create("https://query1.finance.yahoo.com/v8/finance/chart/"
                    + encodedSymbol + "?range=1mo&interval=1d");
            JsonNode root = getJson(uri, "direct ticker lookup for " + candidate, true);
            if (root == null) {
                continue;
            }
            JsonNode result = root.path("chart").path("result").path(0);
            JsonNode meta = result.path("meta");
            String instrumentType = meta.path("instrumentType").asText("").toUpperCase(Locale.ROOT);
            if (result.isMissingNode()
                    || !candidate.equalsIgnoreCase(meta.path("symbol").asText(""))
                    || !("EQUITY".equals(instrumentType) || "ETF".equals(instrumentType))) {
                continue;
            }
            String name = meta.path("longName").asText("");
            if (name.isBlank()) {
                name = meta.path("shortName").asText(candidate);
            }
            String exchange = candidate.endsWith(".BO") ? "BSE" : "NSE";
            if (name.isBlank()) {
                name = candidate;
            }
            String assetType = assetType(instrumentType, name);
            return new YahooListing(candidate, candidate.substring(0, candidate.length() - 3), name, exchange,
                    assetType);
        }
        return null;
    }

    private JsonNode getJson(URI uri, String operation) throws IOException, InterruptedException {
        return getJson(uri, operation, false);
    }

    private JsonNode getJson(URI uri, String operation, boolean notFoundIsEmpty)
            throws IOException, InterruptedException {
        AllowlistedHttpClient.HttpResponseData response;
        try {
            response = httpClient.getResponse(uri, USER_AGENT, List.of(), JSON_ACCEPT);
        } catch (IOException ex) {
            log.warn("Yahoo Finance {} request failed ({}): {}",
                    operation, ex.getClass().getSimpleName(), ex.getMessage());
            throw ex;
        }
        if (notFoundIsEmpty && response.statusCode() == 404) {
            log.debug("Yahoo Finance returned no direct chart match for {}.", operation);
            return null;
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("Yahoo Finance {} request returned HTTP {}.", operation, response.statusCode());
            throw new IOException("Yahoo Finance " + operation + " request returned HTTP "
                    + response.statusCode() + ".");
        }
        try {
            return objectMapper.readTree(response.body());
        } catch (IOException ex) {
            log.warn("Yahoo Finance {} response could not be parsed ({}): {}",
                    operation, ex.getClass().getSimpleName(), ex.getMessage());
            throw ex;
        }
    }

    private static void collectCookies(List<String> setCookieHeaders, Map<String, String> cookies) {
        if (setCookieHeaders == null) {
            return;
        }
        for (String header : setCookieHeaders) {
            String pair = header.split(";", 2)[0].trim();
            int separator = pair.indexOf('=');
            if (separator > 0) {
                cookies.put(pair.substring(0, separator), pair);
            }
        }
    }

    private static boolean isAuthenticationFailure(AllowlistedHttpClient.HttpResponseData response) {
        if (response.statusCode() == 401 || response.statusCode() == 403) {
            return true;
        }
        String body = response.body() == null ? "" : response.body().toLowerCase(Locale.ROOT);
        return body.contains("invalid crumb") || body.contains("invalid cookie") || body.contains("unauthorized");
    }

    private static ZoneId marketZone(String timezoneName) {
        try {
            return ZoneId.of(timezoneName);
        } catch (DateTimeException ex) {
            return ZoneId.of("Asia/Kolkata");
        }
    }

    static String toYahooSymbol(CompanyRecord company) {
        String symbol = company.symbol().toUpperCase(Locale.ROOT);
        if (symbol.startsWith("^") || symbol.contains("=") || symbol.endsWith(".NS") || symbol.endsWith(".BO")) {
            return symbol;
        }
        String suffix = "BSE".equalsIgnoreCase(company.exchange()) ? ".BO" : ".NS";
        return symbol + suffix;
    }

    private static boolean isSupportedSymbol(String symbol, String assetType) {
        return switch (assetType) {
            case "EQUITY", "ETF" -> isExchangeListed(symbol);
            case "INDEX" -> symbol.startsWith("^NSE") || symbol.startsWith("^BSE");
            case "COMMODITY" -> symbol.matches("[A-Z]{1,5}=F");
            default -> false;
        };
    }

    private static boolean isExchangeListed(String symbol) {
        return symbol.endsWith(".NS") || symbol.endsWith(".BO");
    }

    private static String assetType(String quoteType) {
        return switch (quoteType) {
            case "EQUITY" -> "EQUITY";
            case "ETF" -> "ETF";
            case "INDEX" -> "INDEX";
            case "FUTURE", "COMMODITY" -> "COMMODITY";
            default -> null;
        };
    }

    private static String listingExchange(String symbol, String assetType, JsonNode quote) {
        if (symbol.endsWith(".BO") || symbol.startsWith("^BSE")) {
            return "BSE";
        }
        if (symbol.endsWith(".NS") || symbol.startsWith("^NSE")) {
            return "NSE";
        }
        if ("COMMODITY".equals(assetType)) {
            return "COMMODITY";
        }
        String exchange = quote.path("exchDisp").asText("");
        if (exchange.isBlank()) {
            exchange = quote.path("exchange").asText("");
        }
        return exchange.isBlank() || exchange.length() > 16 ? assetType : exchange;
    }

    private static String assetType(String quoteType, JsonNode quote) {
        return assetType(quoteType, quote.path("longname").asText("") + " "
                + quote.path("shortname").asText(""));
    }

    private static String assetType(String quoteType, String name) {
        if ("ETF".equals(quoteType)
                || ("EQUITY".equals(quoteType) && isLikelyEtf(name))) {
            return "ETF";
        }
        return assetType(quoteType);
    }

    private static boolean isLikelyEtf(String name) {
        String normalizedName = name == null ? "" : name.toUpperCase(Locale.ROOT);
        return normalizedName.contains("ETF") || normalizedName.contains("BEES");
    }

    private static BigDecimal decimalAt(JsonNode values, int index) {
        JsonNode value = values.path(index);
        return value.isNumber() ? BigDecimal.valueOf(value.asDouble()) : null;
    }

    private static BigDecimal decimal(JsonNode value) {
        return value.isNumber() ? BigDecimal.valueOf(value.asDouble()) : null;
    }

    private static BigDecimal value(JsonNode parent, String field) {
        JsonNode value = parent.path(field);
        return decimal(value.path("raw")) != null ? decimal(value.path("raw")) : decimal(value);
    }

    public record YahooListing(
            String yahooSymbol,
            String symbol,
            String companyName,
            String exchange,
            String assetType
    ) {
        public YahooListing(String yahooSymbol, String symbol, String companyName, String exchange) {
            this(yahooSymbol, symbol, companyName, exchange, "EQUITY");
        }
    }

    public record YahooFundamentals(
            BigDecimal marketCap,
            BigDecimal peRatio,
            BigDecimal pbRatio,
            BigDecimal roePct,
            BigDecimal debtToEquity
    ) {}

    public record YahooMarketData(
            List<PriceDailyRecord> history,
            BigDecimal latestPrice,
            BigDecimal previousClose,
            long latestVolume,
            LocalDate latestTradeDate
    ) {}

    private record CachedSearch(List<YahooListing> listings, Instant expiresAt) {}

    private record YahooSession(String crumb, List<String> cookies, Instant expiresAt) {}
}
