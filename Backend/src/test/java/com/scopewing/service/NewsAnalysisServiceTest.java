package com.scopewing.service;

import com.scopewing.client.NewsFeedClient;
import com.scopewing.dto.NewsCheckResult;
import com.scopewing.dto.NewsItemDto;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.NewsTag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NewsAnalysisServiceTest {

    @Test
    void detectsPromotionalHypeAndUnverifiedHeadlines() {
        NewsFeedClient client = mock(NewsFeedClient.class);
        NewsAnalysisService service = new NewsAnalysisService(client);

        NewsItemDto hype = service.classifyHeadline(
                "Urgent Alert: Multibagger guaranteed return stock ready to skyrocket",
                "https://news.google.com/sample",
                "Google News RSS",
                Instant.now(),
                false
        );
        assertEquals(NewsTag.PROMOTIONAL_HYPE, hype.tag());
        assertTrue(hype.rationale().contains("multibagger"));

        NewsItemDto unverified = service.classifyHeadline(
                "SynthAlpha quarterly earnings commentary from analysts",
                "https://news.google.com/sample2",
                "Google News RSS",
                Instant.now(),
                false
        );
        assertEquals(NewsTag.UNVERIFIED, unverified.tag());
    }

    @Test
    void sourceFailureReportsUncheckedStatus() {
        NewsFeedClient client = mock(NewsFeedClient.class);
        when(client.fetchSebiNotices()).thenReturn(NewsFeedClient.FeedFetchResult.unavailable("SEBI RSS unavailable"));
        when(client.fetchGoogleNews("SynthAlpha Demo Industries Limited"))
                .thenReturn(NewsFeedClient.FeedFetchResult.unavailable("Google News unavailable"));

        NewsAnalysisService service = new NewsAnalysisService(client);
        CompanyRecord company = new CompanyRecord(
                "SYNTHALPHA", "L99999XX2020SYN000001", "SynthAlpha Demo Industries Limited",
                "NSE", "LISTED", true, "SYNTHETIC_TEST_DATA", null, Instant.now()
        );

        NewsCheckResult result = service.checkNews(company, List.of(), false, Instant.now());
        assertEquals("Unchecked", result.overallStatus());
        assertFalse(result.sebiFeedChecked());
        assertFalse(result.googleNewsChecked());
    }

    @Test
    void companyMentionFilterRejectsUnrelatedHeadlines() {
        assertTrue(NewsAnalysisService.mentionsCompany("SynthAlpha announces Q3 update", "SYNTHALPHA", "synthalpha demo industries"));
        assertFalse(NewsAnalysisService.mentionsCompany("Unrelated cement company opens new plant", "SYNTHALPHA", "synthalpha demo industries"));
    }

    @Test
    void companyNewsClassifiesGoogleHeadlinesAndKeepsStaleFallbackItems() {
        NewsFeedClient client = mock(NewsFeedClient.class);
        Instant published = Instant.parse("2025-01-03T10:00:00Z");
        when(client.fetchSebiNotices()).thenReturn(NewsFeedClient.FeedFetchResult.unavailable("SEBI unavailable"));
        when(client.fetchGoogleNews("Tata Steel")).thenReturn(new NewsFeedClient.FeedFetchResult(
                false,
                List.of(new NewsFeedClient.RawFeedItem(
                        "Tata Steel shares rise after quarterly results",
                        "https://news.google.com/sample",
                        "Reuters",
                        published)),
                "Google News unavailable; showing cached headlines."));

        NewsCheckResult result = new NewsAnalysisService(client).fetchCompanyNews("Tata Steel");

        assertFalse(result.googleNewsChecked());
        assertEquals("Cached headlines; live check unavailable", result.overallStatus());
        assertEquals(1, result.items().size());
        assertEquals("Reuters", result.items().get(0).sourceName());
        assertEquals(NewsTag.UNVERIFIED, result.items().get(0).tag());
        assertTrue(result.items().get(0).rationale().contains("Cached headline"));
    }
}
