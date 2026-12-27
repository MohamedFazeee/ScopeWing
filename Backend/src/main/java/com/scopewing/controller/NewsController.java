package com.scopewing.controller;

import com.scopewing.client.NewsFeedClient;
import com.scopewing.dto.NewsFeedItemDto;
import com.scopewing.dto.NewsFeedResponse;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.service.NewsAnalysisService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/news")
public class NewsController {

    private final NewsFeedClient newsFeedClient;
    private final NewsAnalysisService newsAnalysisService;

    public NewsController(NewsFeedClient newsFeedClient, NewsAnalysisService newsAnalysisService) {
        this.newsFeedClient = newsFeedClient;
        this.newsAnalysisService = newsAnalysisService;
    }

    @GetMapping("/company")
    public NewsCheckResult getCompanyNews(@RequestParam("company") String company) {
        String query = company == null ? "" : company.trim();
        if (query.length() < 2 || query.length() > 100
                || !query.matches("[A-Za-z0-9][A-Za-z0-9 .&'()_-]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid company name or ticker symbol.");
        }
        return newsAnalysisService.fetchCompanyNews(query);
    }

    @GetMapping("/{category}")
    public NewsFeedResponse getFeed(@PathVariable String category) {
        String normalized = category.toLowerCase(java.util.Locale.ROOT);
        if (!normalized.equals("economy") && !normalized.equals("corporate")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Category must be economy or corporate.");
        }

        List<NewsFeedClient.FeedFetchResult> feeds = new ArrayList<>();
        if ("economy".equals(normalized)) {
            feeds.add(newsFeedClient.fetchGoogleNewsTopic("India economy RBI inflation budget"));
        } else {
            feeds.add(newsFeedClient.fetchSebiNotices());
            feeds.add(newsFeedClient.fetchGoogleNewsTopic("India NSE BSE corporate announcements earnings"));
        }

        List<NewsFeedItemDto> items = feeds.stream()
                .flatMap(feed -> feed.items().stream())
                .limit(12)
                .map(item -> {
                    boolean official = item.sourceName().toLowerCase(java.util.Locale.ROOT).contains("sebi");
                    return new NewsFeedItemDto(item.title(), item.url(), item.sourceName(), item.publishedAt(),
                            official ? "OFFICIAL" : "UNVERIFIED",
                            official
                                    ? "SEBI feed item; verify the notice and its date at the linked source."
                                    : "RSS headline only; cross-check against the linked official filing/source.");
                })
                .toList();
        return new NewsFeedResponse(normalized, feeds.stream().anyMatch(NewsFeedClient.FeedFetchResult::checked),
                feeds.stream().map(NewsFeedClient.FeedFetchResult::note).toList(), items);
    }
}
