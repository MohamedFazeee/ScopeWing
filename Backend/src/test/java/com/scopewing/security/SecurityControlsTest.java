package com.scopewing.security;

import com.scopewing.client.AllowlistedHttpClient;
import com.scopewing.client.NewsFeedClient;
import com.scopewing.config.AppProperties;
import com.scopewing.config.RateLimitFilter;
import jakarta.servlet.ServletException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockFilterChain;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityControlsTest {

    @Test
    void allowlistedClientBlocksHttpAndUnapprovedHosts() {
        AppProperties props = new AppProperties(
                false, 10, 10240, 15,
                new AppProperties.Outbound(2000, 2000, 1024, List.of("www.sebi.gov.in")),
                null, null, null, null
        );
        AllowlistedHttpClient client = new AllowlistedHttpClient(props);

        assertThrows(SecurityException.class, () -> client.validateUri(URI.create("http://www.sebi.gov.in/sebirss.xml")));
        assertThrows(SecurityException.class, () -> client.validateUri(URI.create("https://evil.example/ssrf")));
        client.validateUri(URI.create("https://www.sebi.gov.in/sebirss.xml"));
    }

    @Test
    void urlSanitizerRejectsJavascriptAndDataSchemes() {
        assertNull(AllowlistedHttpClient.sanitizeSafeUrl("javascript:alert(1)"));
        assertNull(AllowlistedHttpClient.sanitizeSafeUrl("data:text/html,<script>alert(1)</script>"));
        assertEquals("https://www.sebi.gov.in/", AllowlistedHttpClient.sanitizeSafeUrl("https://www.sebi.gov.in/"));
    }

    @Test
    void rssParserBlocksXxeDoctypePayloads() {
        String maliciousXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <rss><channel><item><title>&xxe;</title><link>https://www.sebi.gov.in/</link></item></channel></rss>
                """;
        assertThrows(Exception.class, () -> NewsFeedClient.parseRssXmlSafely(maliciousXml, "SEBI RSS"));
    }

    @Test
    void rateLimiterEnforcesTenRequestsPerMinutePerIp() {
        AppProperties props = new AppProperties(
                false, 10, 10240, 15, null, null, null, null, null
        );
        RateLimitFilter filter = new RateLimitFilter(props);
        long t0 = 1_000_000L;
        for (int i = 0; i < 10; i++) {
            assertTrue(filter.allowRequest("127.0.0.1", t0 + i * 100));
        }
        assertFalse(filter.allowRequest("127.0.0.1", t0 + 2_000));
        assertTrue(filter.allowRequest("192.0.2.5", t0 + 2_000));
        assertTrue(filter.allowRequest("127.0.0.1", t0 + 61_000));
    }

    @Test
    void loginRequestsAreRateLimitedByRemoteAddressNotCallerSuppliedForwardedHeader()
            throws ServletException, IOException {
        AppProperties props = new AppProperties(false, 1, 10240, 5, null, null, null, null, null);
        RateLimitFilter filter = new RateLimitFilter(props);
        MockHttpServletResponse firstResponse = runLoginRequest(filter, "198.51.100.4");
        MockHttpServletResponse secondResponse = runLoginRequest(filter, "203.0.113.9");

        assertEquals(200, firstResponse.getStatus());
        assertEquals(429, secondResponse.getStatus());
    }

    private static MockHttpServletResponse runLoginRequest(RateLimitFilter filter, String forwardedFor)
            throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/login");
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", forwardedFor);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
