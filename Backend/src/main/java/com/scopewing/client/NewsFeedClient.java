package com.scopewing.client;

import com.scopewing.config.AppProperties;
import org.jsoup.Jsoup;
import org.jsoup.safety.Safelist;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches SEBI RSS and Google News RSS through AllowlistedHttpClient with
 * XXE-disabled XML parsing and in-memory TTL caching.
 */
@Component
public class NewsFeedClient {

    private static final Logger log = LoggerFactory.getLogger(NewsFeedClient.class);

    private final AllowlistedHttpClient httpClient;
    private final AppProperties properties;
    private final Duration cacheTtl;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public NewsFeedClient(AllowlistedHttpClient httpClient, AppProperties properties) {
        this.httpClient = httpClient;
        this.properties = properties;
        int ttlMinutes = Math.max(2, Math.min(5, properties.cacheTtlMinutes()));
        this.cacheTtl = Duration.ofMinutes(ttlMinutes);
    }

    public FeedFetchResult fetchSebiNotices() {
        if (properties.news() == null || !properties.news().enabled()) {
            return FeedFetchResult.unavailable("SEBI RSS feed check is disabled by configuration.");
        }
        String url = properties.news().sebiRssUrl();
        return fetchCachedRss("sebi:" + url, URI.create(url), "SEBI RSS");
    }

    public FeedFetchResult fetchEconomicTimesMarkets() {
        return fetchVerifiedPublisher("Economic Times",
                properties.news() == null ? null : properties.news().economicTimesRssUrl());
    }

    public FeedFetchResult fetchLivemintMarkets() {
        return fetchVerifiedPublisher("Livemint",
                properties.news() == null ? null : properties.news().livemintRssUrl());
    }

    public FeedFetchResult fetchBusinessStandardMarkets() {
        return fetchVerifiedPublisher("Business Standard",
                properties.news() == null ? null : properties.news().businessStandardRssUrl());
    }

    public FeedFetchResult fetchMoneycontrolMarkets() {
        return fetchVerifiedPublisher("Moneycontrol",
                properties.news() == null ? null : properties.news().moneycontrolRssUrl());
    }

    private FeedFetchResult fetchVerifiedPublisher(String publisher, String configuredUrl) {
        if (properties.news() == null || !properties.news().enabled() || configuredUrl == null || configuredUrl.isBlank()) {
            return FeedFetchResult.unavailable(publisher + " RSS feed check is disabled.");
        }
        return fetchCachedRss("publisher:" + publisher + ":" + configuredUrl,
                URI.create(configuredUrl), publisher);
    }

    public FeedFetchResult fetchGoogleNews(String companyNameOrSymbol) {
        if (properties.news() == null || !properties.news().enabled()) {
            return FeedFetchResult.unavailable("Google News RSS feed check is disabled by configuration.");
        }
        String company = companyNameOrSymbol == null ? "" : companyNameOrSymbol.trim();
        String query = company + " NSE stock";
        return fetchGoogleNewsQuery("gnews:" + company.toLowerCase(java.util.Locale.ROOT), query);
    }

    public FeedFetchResult fetchGoogleNewsTopic(String topic) {
        if (properties.news() == null || !properties.news().enabled()) {
            return FeedFetchResult.unavailable("Google News RSS feed check is disabled by configuration.");
        }
        return fetchGoogleNewsQuery("gnews:topic:" + topic.toLowerCase(), topic);
    }

    private FeedFetchResult fetchGoogleNewsQuery(String cacheKey, String query) {
        String safeQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String url = properties.news().googleNewsRssBase() + "?q=" + safeQuery + "&hl=en-IN&gl=IN&ceid=IN:en";
        return fetchCachedRss(cacheKey, URI.create(url), "Google News RSS");
    }

    private FeedFetchResult fetchCachedRss(String cacheKey, URI uri, String sourceName) {
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.result();
        }
        try {
            String xml = httpClient.get(uri,
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36");
            List<RawFeedItem> items = parseRssXmlSafely(xml, sourceName);
            FeedFetchResult result = new FeedFetchResult(true, items, sourceName + " checked successfully.");
            cache.put(cacheKey, new CacheEntry(result, Instant.now().plus(cacheTtl)));
            return result;
        } catch (Exception ex) {
            log.warn("Failed to fetch {}: {}", sourceName, ex.getClass().getSimpleName());
            if (cached != null && !cached.result().items().isEmpty()) {
                return new FeedFetchResult(false, cached.result().items(),
                        sourceName + " unavailable; showing previously fetched cached headlines.");
            }
            return FeedFetchResult.unavailable(sourceName + " unavailable (Unchecked).");
        }
    }

    /**
     * Parses RSS/Atom XML with all external entity (XXE) features strictly disabled.
     */
    public static List<RawFeedItem> parseRssXmlSafely(String xml, String sourceName) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(false);

        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(new InputSource(new StringReader(xml)));

        NodeList nodeList = doc.getElementsByTagName("item");
        List<RawFeedItem> items = new ArrayList<>();
        for (int i = 0; i < Math.min(nodeList.getLength(), 40); i++) {
            Element el = (Element) nodeList.item(i);
            String rawTitle = textContent(el, "title");
            String title = Jsoup.clean(rawTitle, Safelist.none()).trim();
            String link = AllowlistedHttpClient.sanitizeSafeUrl(textContent(el, "link"));
            String publisher = textContent(el, "source").trim();
            Instant publishedAt = parseRssDate(textContent(el, "pubDate"));
            if (!title.isBlank() && link != null) {
                items.add(new RawFeedItem(title, link, publisher.isBlank() ? sourceName : publisher, publishedAt));
            }
        }
        return items;
    }

    private static String textContent(Element parent, String tagName) {
        NodeList list = parent.getElementsByTagName(tagName);
        if (list.getLength() == 0 || list.item(0) == null) {
            return "";
        }
        return list.item(0).getTextContent() == null ? "" : list.item(0).getTextContent();
    }

    private static Instant parseRssDate(String rawDate) {
        if (rawDate == null || rawDate.isBlank()) {
            return null;
        }
        try {
            return ZonedDateTime.parse(rawDate.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (Exception ignored) {
            try {
                return Instant.parse(rawDate.trim());
            } catch (Exception ignoredAgain) {
                return null;
            }
        }
    }

    public record RawFeedItem(String title, String url, String sourceName, Instant publishedAt) {}

    public record FeedFetchResult(boolean checked, List<RawFeedItem> items, String note) {
        public static FeedFetchResult unavailable(String note) {
            return new FeedFetchResult(false, List.of(), note);
        }
    }

    private record CacheEntry(FeedFetchResult result, Instant expiresAt) {}
}
