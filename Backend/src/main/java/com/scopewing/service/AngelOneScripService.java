package com.scopewing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.scopewing.client.AllowlistedHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class AngelOneScripService {

    private static final Logger log = LoggerFactory.getLogger(AngelOneScripService.class);
    private static final URI MASTER_URI = URI.create(
            "https://margincalculator.angelbroking.com/OpenAPI_File/files/OpenAPIScripMaster.json");
    private static final Duration MASTER_TTL = Duration.ofHours(24);
    private static final int MAX_MASTER_BYTES = 64 * 1024 * 1024;
    private static final String JSON_ACCEPT = "application/json";
    private static final Map<String, String> PREFERRED_PREFIX_LISTINGS = Map.of("RELI", "RELIANCE");
    private static final Path CACHE_PATH = Path.of(
            System.getProperty("java.io.tmpdir"), "scopewing", "OpenAPIScripMaster.json");
    private static final DateTimeFormatter ANGEL_EXPIRY_FORMAT =
            DateTimeFormatter.ofPattern("ddMMMyyyy", Locale.ENGLISH);
    private static final AngelInstrument NIFTY_50 = new AngelInstrument(
            "NSE", "99926000", "NIFTY 50", "NIFTY 50", "INDEX", "AMXIDX", null);
    private static final AngelInstrument NIFTY_BANK = new AngelInstrument(
            "NSE", "99926009", "NIFTY BANK", "NIFTY BANK", "INDEX", "AMXIDX", null);
    private static final AngelInstrument SENSEX = new AngelInstrument(
            "BSE", "99919000", "SENSEX", "SENSEX", "INDEX", "AMXIDX", null);
    private static final Map<String, AngelInstrument> CANONICAL_BENCHMARKS = Map.of(
            "NIFTY", NIFTY_50,
            "NIFTY50", NIFTY_50,
            "BANKNIFTY", NIFTY_BANK,
            "NIFTYBANK", NIFTY_BANK,
            "SENSEX", SENSEX
    );

    private final AllowlistedHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private volatile CachedMaster cachedMaster;

    public AngelOneScripService(AllowlistedHttpClient httpClient, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    public List<AngelInstrument> search(String rawQuery) throws IOException, InterruptedException {
        String query = normalize(rawQuery);
        if (query.length() < 2) return List.of();
        LocalDate today = LocalDate.now();
        List<AngelInstrument> matches = loadInstruments().stream()
                .filter(instrument -> matches(instrument, query))
                .filter(instrument -> instrument.expiry() == null || !instrument.expiry().isBefore(today))
                .sorted(searchOrder(query))
                .toList();
        return selectSearchResults(matches, query, 10);
    }

    public Optional<AngelInstrument> find(String rawQuery) throws IOException, InterruptedException {
        String query = normalize(rawQuery);
        if (query.isBlank()) return Optional.empty();
        AngelInstrument canonicalBenchmark = CANONICAL_BENCHMARKS.get(query);
        if (canonicalBenchmark != null) return Optional.of(canonicalBenchmark);
        List<AngelInstrument> matches = search(rawQuery);
        String rawSymbol = rawQuery == null ? "" : rawQuery.trim().toUpperCase(Locale.ROOT);
        Optional<AngelInstrument> benchmark = matches.stream()
                .filter(instrument -> benchmarkPriority(instrument, query) == 0)
                .findFirst();
        if (benchmark.isPresent()) return benchmark;
        Optional<AngelInstrument> exact = matches.stream()
                .filter(instrument -> instrument.symbol().equalsIgnoreCase(rawSymbol))
                .findFirst();
        if (exact.isPresent()) return exact;
        if (rawSymbol.endsWith(".NS") || rawSymbol.endsWith(".BO")) {
            String requiredExchange = rawSymbol.endsWith(".BO") ? "BSE" : "NSE";
            return matches.stream()
                    .filter(instrument -> instrument.exchange().equals(requiredExchange))
                    .findFirst();
        }
        return matches.stream()
                .filter(instrument -> normalize(instrument.companySymbol()).equals(query))
                .findFirst()
                .or(() -> matches.stream().findFirst());
    }

    public Map<String, AngelInstrument> findAllBySymbols(Collection<String> rawSymbols)
            throws IOException, InterruptedException {
        List<String> requested = rawSymbols.stream().map(AngelOneScripService::normalize)
                .filter(value -> !value.isBlank()).distinct().toList();
        if (requested.isEmpty()) return Map.of();
        java.util.Set<String> requestedSet = java.util.Set.copyOf(requested);
        Map<String, List<AngelInstrument>> candidates = new HashMap<>();
        LocalDate today = LocalDate.now();
        for (AngelInstrument instrument : loadInstruments()) {
            if (instrument.expiry() != null && instrument.expiry().isBefore(today)) continue;
            String companySymbol = normalize(instrument.companySymbol());
            String listingSymbol = normalize(instrument.symbol());
            if (requestedSet.contains(companySymbol)) {
                candidates.computeIfAbsent(companySymbol, ignored -> new ArrayList<>()).add(instrument);
            }
            if (!listingSymbol.equals(companySymbol) && requestedSet.contains(listingSymbol)) {
                candidates.computeIfAbsent(listingSymbol, ignored -> new ArrayList<>()).add(instrument);
            }
        }
        Map<String, AngelInstrument> matches = new HashMap<>();
        for (String symbol : requested) {
            List<AngelInstrument> options = candidates.get(symbol);
            if (options != null && !options.isEmpty()) {
                matches.put(symbol, options.stream().sorted(searchOrder(symbol)).findFirst().orElseThrow());
            }
        }
        return Map.copyOf(matches);
    }

    private List<AngelInstrument> loadInstruments() throws IOException, InterruptedException {
        CachedMaster current = cachedMaster;
        Instant now = Instant.now();
        if (current != null && current.fetchedAt().plus(MASTER_TTL).isAfter(now)) {
            return current.instruments();
        }
        synchronized (this) {
            current = cachedMaster;
            now = Instant.now();
            if (current != null && current.fetchedAt().plus(MASTER_TTL).isAfter(now)) {
                return current.instruments();
            }
            if (Files.exists(CACHE_PATH)) {
                Instant modifiedAt = Files.getLastModifiedTime(CACHE_PATH).toInstant();
                if (modifiedAt.plus(MASTER_TTL).isAfter(now)) {
                    List<AngelInstrument> instruments = parseMaster(Files.readString(CACHE_PATH));
                    cachedMaster = new CachedMaster(instruments, modifiedAt);
                    return instruments;
                }
            }
            try {
                AllowlistedHttpClient.HttpResponseData response = httpClient.getResponse(
                        MASTER_URI, "ScopeWing/1.0", List.of(), JSON_ACCEPT, MAX_MASTER_BYTES);
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IOException("Angel One instrument master returned HTTP "
                            + response.statusCode() + ".");
                }
                List<AngelInstrument> instruments = parseMaster(response.body());
                writeCache(response.body());
                cachedMaster = new CachedMaster(instruments, Instant.now());
                return instruments;
            } catch (IOException ex) {
                if (Files.exists(CACHE_PATH)) {
                    log.warn("Angel One instrument master refresh failed ({}); using the local stale copy: {}",
                            ex.getClass().getSimpleName(), ex.getMessage());
                    List<AngelInstrument> instruments = parseMaster(Files.readString(CACHE_PATH));
                    cachedMaster = new CachedMaster(instruments, Files.getLastModifiedTime(CACHE_PATH)
                            .toInstant());
                    return instruments;
                }
                log.warn("Angel One instrument master could not be loaded ({}): {}",
                        ex.getClass().getSimpleName(), ex.getMessage());
                throw ex;
            }
        }
    }

    private void writeCache(String body) throws IOException {
        Path parent = CACHE_PATH.getParent();
        Files.createDirectories(parent);
        Path temporaryFile = Files.createTempFile(parent, "OpenAPIScripMaster", ".tmp");
        try {
            Files.writeString(temporaryFile, body);
            try {
                Files.move(temporaryFile, CACHE_PATH, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporaryFile, CACHE_PATH, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
    }

    static List<AngelInstrument> parseMaster(String json) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        List<AngelInstrument> instruments = new ArrayList<>();
        try (JsonParser parser = mapper.createParser(json)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) {
                throw new IOException("Angel One instrument master was not a JSON array.");
            }
            JsonToken token;
            while ((token = parser.nextToken()) != JsonToken.END_ARRAY) {
                if (token == null) {
                    throw new IOException("Angel One instrument master ended before the array closed.");
                }
                if (token != JsonToken.START_OBJECT) {
                    parser.skipChildren();
                    continue;
                }
                AngelInstrument instrument = parseInstrument(mapper.readTree(parser));
                if (instrument != null) instruments.add(instrument);
            }
        }
        return List.copyOf(instruments);
    }

    private static AngelInstrument parseInstrument(JsonNode item) {
        String exchange = text(item, "exch_seg").toUpperCase(Locale.ROOT);
        String token = text(item, "token");
        String symbol = text(item, "symbol");
        String name = text(item, "name");
        String instrumentType = text(item, "instrumenttype").toUpperCase(Locale.ROOT);
        if (token.isBlank() || symbol.isBlank() || name.isBlank()) return null;

        String assetType = null;
        if ("NSE".equals(exchange) || "BSE".equals(exchange)) {
            if (instrumentType.contains("IDX") && isSupportedIndex(symbol + " " + name)) {
                assetType = "INDEX";
            } else if ("EQ".equals(instrumentType) || symbol.toUpperCase(Locale.ROOT).endsWith("-EQ")
                    || isEtfName(symbol + " " + name)) {
                assetType = isEtfName(symbol + " " + name) ? "ETF" : "EQUITY";
            }
        } else if ("NFO".equals(exchange) && instrumentType.startsWith("FUT")) {
            assetType = "FUT";
        } else if ("MCX".equals(exchange) && instrumentType.startsWith("FUT")
                && isSupportedCommodity(symbol + " " + name)) {
            assetType = "MCX";
        }
        if (assetType == null) return null;
        return new AngelInstrument(exchange, token, symbol, name, assetType, instrumentType,
                parseExpiry(text(item, "expiry")));
    }

    private static String text(JsonNode node, String key) {
        JsonNode value = node.path(key);
        return value.isMissingNode() || value.isNull() ? "" : value.asText("").trim();
    }

    private static boolean matches(AngelInstrument instrument, String query) {
        return normalize(instrument.symbol()).contains(query)
                || normalize(instrument.name()).contains(query);
    }

    static Comparator<AngelInstrument> searchOrder(String query) {
        Comparator<AngelInstrument> order = Comparator
                .comparingInt((AngelInstrument item) -> benchmarkPriority(item, query))
                .thenComparingInt(item -> preferredPrefixPriority(item, query));
        boolean futuresQuery = "FUT".equals(normalize(query)) || "FUTURES".equals(normalize(query));
        if (futuresQuery) {
            order = order.thenComparingInt(item -> instrumentPriority(item, query))
                    .thenComparingInt(item -> matchPriority(item, query))
                    .thenComparingInt(item -> exactNameMatch(item, query) ? 0 : 1);
        } else {
            order = order.thenComparingInt(item -> matchPriority(item, query))
                    .thenComparingInt(item -> exactNameMatch(item, query) ? 0 : 1)
                    .thenComparingInt(item -> instrumentPriority(item, query));
        }
        return order
                .thenComparingInt(item -> item.symbol().length())
                .thenComparing(AngelInstrument::symbol);
    }

    private static int preferredPrefixPriority(AngelInstrument item, String query) {
        String preferredSymbol = PREFERRED_PREFIX_LISTINGS.get(normalize(query));
        return preferredSymbol != null
                && "NSE".equals(item.exchange())
                && "EQUITY".equals(item.assetType())
                && preferredSymbol.equals(normalize(item.companySymbol())) ? 0 : 1;
    }

    private static int matchPriority(AngelInstrument item, String query) {
        String normalizedQuery = normalize(query);
        String symbol = normalize(item.symbol());
        String name = normalize(item.name());
        if (symbol.equals(normalizedQuery) || name.equals(normalizedQuery)) return 0;
        if (symbol.startsWith(normalizedQuery) || name.startsWith(normalizedQuery)) return 1;
        return 2;
    }

    private static int instrumentPriority(AngelInstrument item, String query) {
        boolean futuresQuery = "FUT".equals(normalize(query)) || "FUTURES".equals(normalize(query));
        boolean equity = "EQ".equals(item.instrumentType());
        boolean future = item.instrumentType().startsWith("FUT") || "FUT".equals(item.assetType());
        if (futuresQuery) {
            if (future) return 0;
            if (equity) return 1;
        } else {
            if (equity) return 0;
            if (future) return 1;
        }
        return 2;
    }

    private static int benchmarkPriority(AngelInstrument item, String query) {
        String normalizedQuery = normalize(query);
        String symbol = normalize(item.symbol());
        String name = normalize(item.name());
        return switch (normalizedQuery) {
            case "NIFTY", "NIFTY50" -> isBenchmark(item, "NSE")
                    && ("99926000".equals(item.token()) || "NIFTY50".equals(symbol)
                    || "NIFTY50".equals(name)) ? 0 : 1;
            case "BANKNIFTY", "NIFTYBANK" -> isBenchmark(item, "NSE")
                    && ("99926009".equals(item.token()) || "NIFTYBANK".equals(symbol)
                    || "NIFTYBANK".equals(name)) ? 0 : 1;
            case "SENSEX" -> isBenchmark(item, "BSE")
                    && ("99919000".equals(item.token()) || "SENSEX".equals(symbol)
                    || "SENSEX".equals(name)) ? 0 : 1;
            default -> 1;
        };
    }

    private static boolean isBenchmark(AngelInstrument item, String exchange) {
        return "INDEX".equals(item.assetType()) && exchange.equals(item.exchange());
    }

    private static boolean exactNameMatch(AngelInstrument item, String query) {
        return normalize(item.name()).equals(normalize(query));
    }

    static List<AngelInstrument> selectSearchResults(
            List<AngelInstrument> matches, String query, int resultLimit
    ) {
        if (resultLimit <= 0) return List.of();
        List<AngelInstrument> results = new ArrayList<>();
        matches.stream()
                .filter(instrument -> benchmarkPriority(instrument, query) == 0)
                .limit(resultLimit)
                .forEach(results::add);
        if (results.size() >= resultLimit) return List.copyOf(results);
        matches.stream()
                .filter(instrument -> exactNameMatch(instrument, query))
                .filter(instrument -> !results.contains(instrument))
                .findFirst()
                .ifPresent(results::add);
        if (results.size() >= resultLimit) return List.copyOf(results);
        matches.stream()
                .filter(instrument -> normalize(instrument.symbol()).equals(normalize(query)))
                .filter(instrument -> !results.contains(instrument))
                .limit(Math.max(0, resultLimit - results.size()))
                .forEach(results::add);
        if (results.size() >= resultLimit) return List.copyOf(results);

        List<String> assetTypes = "FUT".equals(normalize(query)) || "FUTURES".equals(normalize(query))
                ? List.of("FUT", "INDEX", "EQUITY", "ETF", "MCX")
                : List.of("INDEX", "EQUITY", "ETF", "FUT", "MCX");
        int position = 0;
        while (results.size() < resultLimit) {
            boolean added = false;
            for (String assetType : assetTypes) {
                int index = position;
                matches.stream()
                        .filter(instrument -> assetType.equals(instrument.assetType()))
                        .filter(instrument -> !results.contains(instrument))
                        .skip(index)
                        .findFirst()
                        .ifPresent(results::add);
                if (results.size() >= resultLimit) break;
                added = true;
            }
            if (!added) break;
            position++;
            if (position >= matches.size()) break;
        }
        return List.copyOf(results);
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT)
                .replaceFirst("(?i)\\.(NS|BO)$", "")
                .replaceFirst("(?i)-EQ$", "")
                .replaceAll("[^A-Z0-9]", "");
    }

    private static boolean isSupportedIndex(String value) {
        String normalized = value.toUpperCase(Locale.ROOT);
        return normalized.contains("NIFTY") || normalized.contains("BANKNIFTY")
                || normalized.contains("SENSEX");
    }

    private static boolean isEtfName(String value) {
        String normalized = value.toUpperCase(Locale.ROOT);
        return normalized.contains("ETF") || normalized.contains("BEES");
    }

    private static boolean isSupportedCommodity(String value) {
        String normalized = value.toUpperCase(Locale.ROOT);
        return normalized.contains("GOLD") || normalized.contains("SILVER")
                || normalized.contains("CRUDEOIL");
    }

    private static LocalDate parseExpiry(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value.toUpperCase(Locale.ROOT), ANGEL_EXPIRY_FORMAT);
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDate.parse(value);
            } catch (DateTimeParseException ignoredIso) {
                return null;
            }
        }
    }

    public record AngelInstrument(
            String exchange,
            String token,
            String symbol,
            String name,
            String assetType,
            String instrumentType,
            LocalDate expiry
    ) {
        public String companySymbol() {
            return symbol.replaceFirst("(?i)-EQ$", "");
        }

        public String displayName() {
            if (isBenchmark(this, "NSE") && "99926000".equals(token)) return "NIFTY 50";
            if (benchmarkPriority(this, "BANKNIFTY") == 0) return "NIFTY BANK";
            if (benchmarkPriority(this, "SENSEX") == 0) return "SENSEX";
            return name;
        }
    }

    private record CachedMaster(List<AngelInstrument> instruments, Instant fetchedAt) {}
}
