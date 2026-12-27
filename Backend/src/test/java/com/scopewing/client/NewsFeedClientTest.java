package com.scopewing.client;

import com.scopewing.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

class NewsFeedClientTest {

    @Test
    void parsesGoogleRssPublisherLinkTitleAndPublishedDate() throws Exception {
        String xml = """
                <rss><channel><item>
                  <title>Tata Steel files quarterly results</title>
                  <link>https://news.example.com/story</link>
                  <source url="https://news.example.com">Example News</source>
                  <pubDate>Fri, 03 Jan 2025 10:00:00 GMT</pubDate>
                </item></channel></rss>
                """;

        var items = NewsFeedClient.parseRssXmlSafely(xml, "Google News RSS");

        assertEquals(1, items.size());
        assertEquals("Tata Steel files quarterly results", items.get(0).title());
        assertEquals("https://news.example.com/story", items.get(0).url());
        assertEquals("Example News", items.get(0).sourceName());
        assertEquals(Instant.parse("2025-01-03T10:00:00Z"), items.get(0).publishedAt());
    }

    @Test
    void queriesGoogleNewsForTheCompanyAndIndianMarket() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.get(any(URI.class), anyString())).thenReturn("<rss><channel/></rss>");
        AppProperties properties = new AppProperties(false, 10, 10240, 5, null,
                new AppProperties.News(true, "https://www.sebi.gov.in/sebirss.xml",
                        "https://news.google.com/rss/search"),
                null, null, null);

        new NewsFeedClient(httpClient, properties).fetchGoogleNews("Tata Steel");

        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        ArgumentCaptor<String> userAgent = ArgumentCaptor.forClass(String.class);
        verify(httpClient).get(uri.capture(), userAgent.capture());
        String query = java.net.URLDecoder.decode(uri.getValue().getRawQuery(),
                java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(query.contains("hl=en-IN&gl=IN&ceid=IN:en"));
        assertTrue(query.contains("q=Tata Steel NSE stock"));
        assertTrue(userAgent.getValue().startsWith("Mozilla/5.0"));
    }
}
