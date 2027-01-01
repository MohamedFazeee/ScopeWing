package com.scopewing.service;

import com.scopewing.client.AllowlistedHttpClient;
import com.scopewing.client.NewsFeedClient;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.NewsItemDto;
import com.scopewing.model.AnnouncementRecord;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.NewsTag;
import opennlp.tools.tokenize.SimpleTokenizer;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Aggregates official stored announcements, SEBI RSS notices, and Google News RSS headlines,
 * then classifies each item deterministically as Official, Unverified, or Promotional Hype.
 */
@Service
public class NewsAnalysisService {

    private static final List<String> HYPE_PHRASES = List.of(
            "multibagger", "guaranteed return", "guaranteed profit", "sure shot", "jackpot",
            "double your money", "triple your money", "rocket", "skyrocket", "must buy",
            "buy now", "urgent alert", "zero risk", "risk free", "massive return",
            "explosive rally", "100% return", "next big thing", "insider tip", "operator pick",
            "hot tip", "wealth creator alert", "target hit", "dont miss", "don't miss"
    );

    private static final Set<String> HYPE_TOKENS = Set.of(
            "multibagger", "jackpot", "skyrocket", "explosive", "guaranteed",
            "urgent", "sureshot", "penny", "rocket", "moonshot"
    );

    private final NewsFeedClient newsFeedClient;

    public NewsAnalysisService(NewsFeedClient newsFeedClient) {
        this.newsFeedClient = newsFeedClient;
    }

    public NewsCheckResult checkNews(
            CompanyRecord company,
            List<AnnouncementRecord> storedOfficialAnnouncements,
            boolean officialDbChecked,
            Instant checkedAt
    ) {
        List<NewsItemDto> items = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        // 1. Stored official announcements (from DB / imported exchange filings)
        if (officialDbChecked) {
            int count = storedOfficialAnnouncements != null ? storedOfficialAnnouncements.size() : 0;
            notes.add("Official announcement store checked (" + count + " filing(s) found for " + company.symbol() + ").");
            if (storedOfficialAnnouncements != null) {
                for (AnnouncementRecord a : storedOfficialAnnouncements) {
                    items.add(new NewsItemDto(
                            a.title(),
                            AllowlistedHttpClient.sanitizeSafeUrl(a.url()),
                            a.sourceName(),
                            a.publishedAt(),
                            NewsTag.OFFICIAL,
                            NewsTag.OFFICIAL.getLabel(),
                            "Stored official exchange/regulatory announcement for " + company.symbol() + ".",
                            a.synthetic()
                    ));
                }
            }
        } else {
            notes.add("Official announcement store was unavailable (Unchecked).");
        }

        // 2. Live SEBI RSS
        String coreName = IdentityService.normalizeName(company.name());
        NewsFeedClient.FeedFetchResult sebiResult = newsFeedClient.fetchSebiNotices();
        if (sebiResult != null) {
            notes.add(sebiResult.note());
            for (NewsFeedClient.RawFeedItem raw : sebiResult.items()) {
                if (mentionsCompany(raw.title(), company.symbol(), coreName)) {
                    NewsItemDto headline = new NewsItemDto(
                            raw.title(),
                            raw.url(),
                            raw.sourceName(),
                            raw.publishedAt(),
                            NewsTag.OFFICIAL,
                            NewsTag.OFFICIAL.getLabel(),
                            "Published on official SEBI RSS feed and references the company.",
                            false
                    );
                    items.add(withCacheNote(headline, sebiResult.checked()));
                }
            }
        }

        // 3. Verified Indian financial publishers
        boolean verifiedFeedChecked = false;
        for (NewsFeedClient.FeedFetchResult feed : fetchVerifiedMarketFeeds()) {
            if (feed == null) continue;
            notes.add(feed.note());
            verifiedFeedChecked |= feed.checked();
            for (NewsFeedClient.RawFeedItem raw : feed.items()) {
                if (!mentionsCompany(raw.title(), company.symbol(), coreName)) continue;
                items.add(new NewsItemDto(
                        raw.title(), raw.url(), publisherName(raw.sourceName()), raw.publishedAt(),
                        NewsTag.OFFICIAL, "Verified source",
                        "Relevant financial-market headline from a verified publisher.",
                        false, publisherName(raw.sourceName()), true));
            }
        }

        boolean sebiChecked = sebiResult != null && sebiResult.checked();
        boolean anyChecked = officialDbChecked || sebiChecked || verifiedFeedChecked;
        String overallStatus = !anyChecked
                ? "Unchecked"
                : (sebiChecked && verifiedFeedChecked && officialDbChecked)
                ? "All sources checked"
                : "Partially checked";

        return new NewsCheckResult(
                officialDbChecked,
                sebiChecked,
                verifiedFeedChecked,
                overallStatus,
                items.stream().distinct().limit(5).toList(),
                notes,
                checkedAt
        );
    }

    public NewsCheckResult fetchCompanyNews(String companyNameOrSymbol) {
        String coreName = IdentityService.normalizeName(companyNameOrSymbol);
        NewsFeedClient.FeedFetchResult sebi = newsFeedClient.fetchSebiNotices();
        List<NewsItemDto> items = new ArrayList<>();
        if (sebi != null) {
            for (NewsFeedClient.RawFeedItem raw : sebi.items()) {
            if (mentionsCompany(raw.title(), null, coreName)) {
                NewsItemDto headline = new NewsItemDto(raw.title(), raw.url(), raw.sourceName(), raw.publishedAt(),
                        NewsTag.OFFICIAL, NewsTag.OFFICIAL.getLabel(),
                        "Published on the official SEBI RSS feed and references this company.", false);
                items.add(new NewsItemDto(headline.title(), headline.url(), "SEBI",
                        headline.publishedAt(), headline.tag(), headline.tagLabel(),
                        headline.rationale(), false, "SEBI", true));
            }
            }
        }
        boolean verifiedFeedChecked = false;
        List<NewsItemDto> generalVerified = new ArrayList<>();
        List<NewsFeedClient.FeedFetchResult> verifiedFeeds = fetchVerifiedMarketFeeds();
        for (NewsFeedClient.FeedFetchResult feed : verifiedFeeds) {
            if (feed == null) continue;
            verifiedFeedChecked |= feed.checked();
            for (NewsFeedClient.RawFeedItem raw : feed.items()) {
                String publisher = publisherName(raw.sourceName());
                NewsItemDto item = new NewsItemDto(
                        raw.title(), raw.url(), publisher, raw.publishedAt(),
                        NewsTag.OFFICIAL, "Verified source",
                        "Verified Indian financial-market report.", false, publisher, true);
                if (mentionsCompany(raw.title(), companyNameOrSymbol, coreName)) {
                    items.add(item);
                }
                generalVerified.add(item);
            }
        }
        if (items.isEmpty()) {
            items.addAll(generalVerified);
        }
        List<NewsItemDto> topFive = items.stream()
                .filter(item -> item.url() != null && item.verified())
                .distinct()
                .sorted((a, b) -> comparePublished(b.publishedAt(), a.publishedAt()))
                .limit(5)
                .toList();
        boolean checked = (sebi != null && sebi.checked()) || verifiedFeedChecked;
        String status = checked ? "Verified sources checked" : "Verified sources temporarily unavailable";
        List<String> notes = new ArrayList<>();
        if (sebi != null) notes.add(sebi.note());
        verifiedFeeds.stream().filter(feed -> feed != null).forEach(feed -> notes.add(feed.note()));
        return new NewsCheckResult(false, sebi.checked(), verifiedFeedChecked, status, topFive,
                notes, Instant.now());
    }

    private List<NewsFeedClient.FeedFetchResult> fetchVerifiedMarketFeeds() {
        List<NewsFeedClient.FeedFetchResult> feeds = new ArrayList<>();
        feeds.add(newsFeedClient.fetchEconomicTimesMarkets());
        feeds.add(newsFeedClient.fetchLivemintMarkets());
        feeds.add(newsFeedClient.fetchBusinessStandardMarkets());
        feeds.add(newsFeedClient.fetchMoneycontrolMarkets());
        return feeds;
    }

    private static String publisherName(String sourceName) {
        String lower = sourceName == null ? "" : sourceName.toLowerCase(Locale.ROOT);
        if (lower.contains("economic")) return "Economic Times";
        if (lower.contains("livemint")) return "Livemint";
        if (lower.contains("business standard")) return "Business Standard";
        if (lower.contains("moneycontrol")) return "Moneycontrol";
        if (lower.contains("sebi")) return "SEBI";
        return sourceName == null || sourceName.isBlank() ? "Verified Financial Publisher" : sourceName;
    }

    private static int comparePublished(Instant left, Instant right) {
        if (left == null && right == null) return 0;
        if (left == null) return 1;
        if (right == null) return -1;
        return left.compareTo(right);
    }

    private static NewsItemDto withCacheNote(NewsItemDto item, boolean liveCheckSucceeded) {
        if (liveCheckSucceeded) {
            return item;
        }
        return new NewsItemDto(item.title(), item.url(), item.sourceName(), item.publishedAt(),
                item.tag(), item.tagLabel(), item.rationale() + " Cached headline; current RSS refresh failed.",
                item.synthetic());
    }

    /**
     * Pure deterministic headline classifier using Apache OpenNLP tokenization.
     */
    public NewsItemDto classifyHeadline(
            String title,
            String url,
            String sourceName,
            Instant publishedAt,
            boolean synthetic
    ) {
        List<String> matchedSignals = detectHypeSignals(title);
        String safeUrl = AllowlistedHttpClient.sanitizeSafeUrl(url);
        if (!matchedSignals.isEmpty()) {
            return new NewsItemDto(
                    title,
                    safeUrl,
                    sourceName,
                    publishedAt,
                    NewsTag.PROMOTIONAL_HYPE,
                    NewsTag.PROMOTIONAL_HYPE.getLabel(),
                    "Contains promotional/hype signal wording: " + String.join(", ", matchedSignals)
                            + ". Treat as a signal to verify independently, not proof of wrongdoing.",
                    synthetic
            );
        }
        return new NewsItemDto(
                title,
                safeUrl,
                sourceName,
                publishedAt,
                NewsTag.UNVERIFIED,
                NewsTag.UNVERIFIED.getLabel(),
                "Unofficial media headline without hype keywords; cross-check against official exchange filings.",
                synthetic
        );
    }

    public static List<String> detectHypeSignals(String title) {
        if (title == null || title.isBlank()) {
            return List.of();
        }
        String lower = title.toLowerCase(Locale.ROOT);
        Set<String> matched = new LinkedHashSet<>();

        for (String phrase : HYPE_PHRASES) {
            if (lower.contains(phrase)) {
                matched.add(phrase);
            }
        }

        String[] tokens = SimpleTokenizer.INSTANCE.tokenize(lower);
        for (String token : tokens) {
            if (HYPE_TOKENS.contains(token)) {
                matched.add(token);
            }
        }
        return List.copyOf(matched);
    }

    public static boolean mentionsCompany(String title, String symbol, String normalizedCoreName) {
        if (title == null || title.isBlank()) {
            return false;
        }
        String lower = title.toLowerCase(Locale.ROOT);
        if (symbol != null && !symbol.isBlank() && lower.contains(symbol.toLowerCase(Locale.ROOT))) {
            return true;
        }
        if (normalizedCoreName == null || normalizedCoreName.length() < 4) {
            return false;
        }
        String[] words = normalizedCoreName.split("\\s+");
        if (lower.contains(normalizedCoreName)) {
            return true;
        }
        // Require the first distinctive word (len >= 5) to reduce false-positive name collisions
        return words.length > 0 && words[0].length() >= 5 && lower.contains(words[0]);
    }
}
