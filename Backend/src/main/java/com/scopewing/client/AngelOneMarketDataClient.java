package com.scopewing.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.dto.MarketCandleDto;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.service.AngelOneAuthService;
import com.scopewing.service.AngelOneScripService.AngelInstrument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class AngelOneMarketDataClient {

    private static final Logger log = LoggerFactory.getLogger(AngelOneMarketDataClient.class);
    private static final URI QUOTE_URI = URI.create(
            "https://apiconnect.angelone.in/rest/secure/angelbroking/market/v1/quote/");
    private static final URI CANDLE_URI = URI.create(
            "https://apiconnect.angelone.in/rest/secure/angelbroking/historical/v1/getCandleData");
    private static final ZoneId INDIA_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter REQUEST_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final AllowlistedHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final AngelOneAuthService authService;

    public AngelOneMarketDataClient(
            AllowlistedHttpClient httpClient,
            ObjectMapper objectMapper,
            AngelOneAuthService authService
    ) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.authService = authService;
    }

    public AngelQuote fetchQuote(AngelInstrument instrument) throws IOException, InterruptedException {
        Map<String, Object> exchangeTokens = Map.of(instrument.exchange(), List.of(instrument.token()));
        JsonNode root = post(QUOTE_URI, Map.of("mode", "FULL", "exchangeTokens", exchangeTokens),
                "Angel One quote for " + instrument.symbol());
        JsonNode fetched = root.path("data").path("fetched");
        for (JsonNode quote : fetched) {
            if (instrument.token().equals(quote.path("symbolToken").asText(""))) {
                return mapQuote(quote);
            }
        }
        throw new IOException("Angel One did not return a quote for instrument " + instrument.symbol() + ".");
    }

    public Map<String, AngelQuote> fetchQuotes(List<AngelInstrument> instruments)
            throws IOException, InterruptedException {
        Map<String, AngelQuote> quotes = new HashMap<>();
        Map<String, List<AngelInstrument>> byExchange = instruments.stream()
                .collect(java.util.stream.Collectors.groupingBy(AngelInstrument::exchange));
        for (Map.Entry<String, List<AngelInstrument>> entry : byExchange.entrySet()) {
            List<AngelInstrument> exchangeInstruments = entry.getValue();
            for (int start = 0; start < exchangeInstruments.size(); start += 50) {
                List<AngelInstrument> batch = exchangeInstruments.subList(
                        start, Math.min(start + 50, exchangeInstruments.size()));
                List<String> tokens = batch.stream().map(AngelInstrument::token).distinct().toList();
                JsonNode root = post(QUOTE_URI,
                        Map.of("mode", "FULL", "exchangeTokens", Map.of(entry.getKey(), tokens)),
                        "Angel One batch quote for " + entry.getKey());
                JsonNode fetched = root.path("data").path("fetched");
                for (AngelInstrument instrument : batch) {
                    for (JsonNode quote : fetched) {
                        if (instrument.token().equals(quote.path("symbolToken").asText(""))) {
                            quotes.put(instrument.exchange() + ":" + instrument.token(), mapQuote(quote));
                            break;
                        }
                    }
                }
            }
        }
        return Map.copyOf(quotes);
    }

    public List<PriceDailyRecord> fetchDailyHistory(AngelInstrument instrument, String marketSymbol)
            throws IOException, InterruptedException {
        LocalDateTime now = LocalDateTime.now(INDIA_ZONE);
        LocalDateTime from = now.minusDays(30);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("exchange", instrument.exchange());
        body.put("symboltoken", instrument.token());
        body.put("interval", "ONE_DAY");
        body.put("fromdate", from.format(REQUEST_DATE_FORMAT));
        body.put("todate", now.format(REQUEST_DATE_FORMAT));

        JsonNode root = post(CANDLE_URI, body, "Angel One daily candles for " + instrument.symbol());
        JsonNode candles = root.path("data");
        if (!candles.isArray()) return List.of();
        List<PriceDailyRecord> records = new ArrayList<>();
        for (JsonNode candle : candles) {
            if (!candle.isArray() || candle.size() < 6) continue;
            LocalDate date = parseDate(candle.path(0).asText(""));
            BigDecimal open = decimal(candle.path(1));
            BigDecimal high = decimal(candle.path(2));
            BigDecimal low = decimal(candle.path(3));
            BigDecimal close = decimal(candle.path(4));
            if (date == null || open == null || high == null || low == null || close == null) continue;
            records.add(new PriceDailyRecord(marketSymbol, date, open, high, low, close,
                    candle.path(5).asLong(0), false, "Live Market Data", null));
        }
        records.sort(Comparator.comparing(PriceDailyRecord::tradeDate));
        return List.copyOf(records);
    }

    public List<MarketCandleDto> fetchCandles(
            AngelInstrument instrument,
            String interval,
            LocalDateTime from,
            LocalDateTime to
    ) throws IOException, InterruptedException {
        String fromDate = from.format(REQUEST_DATE_FORMAT);
        String toDate = to.format(REQUEST_DATE_FORMAT);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("exchange", instrument.exchange());
        body.put("symboltoken", instrument.token());
        body.put("interval", interval);
        body.put("fromdate", fromDate);
        body.put("todate", toDate);

        log.info("Angel One getCandleData request exchange={} symboltoken={} interval={} fromdate={} todate={}",
                instrument.exchange(), instrument.token(), interval, fromDate, toDate);
        JsonNode response = post(CANDLE_URI, body, "Angel One " + interval + " candles for " + instrument.symbol());
        JsonNode candles = response.path("data");
        if (!candles.isArray()) {
            log.warn("Angel One getCandleData returned no candle array for exchange={} symboltoken={} "
                            + "interval={} (errorcode={}, message={}).",
                    instrument.exchange(), instrument.token(), interval,
                    response.path("errorcode").asText(""), response.path("message").asText(""));
            return List.of();
        }
        if (candles.isEmpty()) {
            log.warn("Angel One getCandleData returned zero candles for exchange={} symboltoken={} "
                            + "interval={} (errorcode={}, message={}).",
                    instrument.exchange(), instrument.token(), interval,
                    response.path("errorcode").asText(""), response.path("message").asText(""));
            return List.of();
        }
        List<MarketCandleDto> result = new ArrayList<>();
        for (JsonNode candle : candles) {
            if (!candle.isArray() || candle.size() < 6) continue;
            Long time = parseCandleTime(candle.path(0).asText(""));
            BigDecimal open = decimal(candle.path(1));
            BigDecimal high = decimal(candle.path(2));
            BigDecimal low = decimal(candle.path(3));
            BigDecimal close = decimal(candle.path(4));
            if (time == null || open == null || high == null || low == null || close == null) continue;
            result.add(new MarketCandleDto(time, open, high, low, close, candle.path(5).asLong(0)));
        }
        result.sort(Comparator.comparingLong(MarketCandleDto::time));
        return List.copyOf(result);
    }

    private JsonNode post(URI uri, Map<String, ?> body, String operation)
            throws IOException, InterruptedException {
        AngelOneAuthService.Session session = authService.getSession();
        String jsonBody = objectMapper.writeValueAsString(body);
        AllowlistedHttpClient.HttpResponseData response =
                httpClient.postJsonResponse(uri, jsonBody, authService.authorizedHeaders(session));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            try {
                JsonNode error = objectMapper.readTree(response.body());
                log.warn("{} returned HTTP {} (errorcode={}, message={}).",
                        operation, response.statusCode(), error.path("errorcode").asText(""),
                        error.path("message").asText(""));
            } catch (IOException parseException) {
                log.warn("{} returned HTTP {} with a non-JSON error response.",
                        operation, response.statusCode());
            }
            throw new IOException(operation + " returned HTTP " + response.statusCode() + ".");
        }
        JsonNode root = objectMapper.readTree(response.body());
        if (root == null) {
            log.warn("{} returned an empty response body.", operation);
            throw new IOException(operation + " returned an empty response body.");
        }
        if (!root.path("status").asBoolean(false)) {
            String errorCode = root.path("errorcode").asText("");
            String message = root.path("message").asText("Request was rejected.");
            log.warn("{} was rejected by Angel One (errorcode={}): {}", operation, errorCode, message);
            throw new IOException(operation + " was rejected (errorcode=" + errorCode + "): " + message);
        }
        return root;
    }

    private static AngelQuote mapQuote(JsonNode quote) throws IOException {
        BigDecimal ltp = decimal(quote.path("ltp"));
        if (ltp == null) throw new IOException("Angel One quote did not contain a valid LTP.");
        BigDecimal close = decimal(quote.path("close"));
        BigDecimal netChange = decimal(quote.path("netChange"));
        BigDecimal previousClose = close != null ? close
                : netChange != null ? ltp.subtract(netChange) : null;
        BigDecimal changePct = decimal(quote.path("percentChange"));
        if (changePct == null && previousClose != null && previousClose.signum() > 0) {
            changePct = ltp.subtract(previousClose).multiply(BigDecimal.valueOf(100))
                    .divide(previousClose, 2, java.math.RoundingMode.HALF_UP);
        }
        long volume = quote.path("volume").asLong(quote.path("tradeVolume").asLong(0));
        return new AngelQuote(
                ltp,
                previousClose,
                changePct,
                volume,
                LocalDate.now(INDIA_ZONE),
                decimal(quote.path("open")),
                decimal(quote.path("high")),
                decimal(quote.path("low"))
        );
    }

    private static BigDecimal decimal(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        String text = node.asText("");
        if (text.isBlank()) return null;
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OffsetDateTime.parse(raw).toLocalDate();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(raw).toLocalDate();
            } catch (DateTimeParseException ignoredLocal) {
                try {
                    return Instant.parse(raw).atZone(INDIA_ZONE).toLocalDate();
                } catch (DateTimeParseException ignoredInstant) {
                    return null;
                }
            }
        }
    }

    private static Long parseCandleTime(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return OffsetDateTime.parse(raw).toEpochSecond();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(raw).atZone(INDIA_ZONE).toEpochSecond();
            } catch (DateTimeParseException ignoredLocal) {
                try {
                    return Instant.parse(raw).getEpochSecond();
                } catch (DateTimeParseException ignoredInstant) {
                    return null;
                }
            }
        }
    }

    public record AngelQuote(
            BigDecimal latestPrice,
            BigDecimal previousClose,
            BigDecimal changePct,
            long volume,
            LocalDate tradeDate,
            BigDecimal open,
            BigDecimal dayHigh,
            BigDecimal dayLow
    ) {
        public AngelQuote(
                BigDecimal latestPrice,
                BigDecimal previousClose,
                BigDecimal changePct,
                long volume,
                LocalDate tradeDate
        ) {
            this(latestPrice, previousClose, changePct, volume, tradeDate, null, null, null);
        }
    }
}
