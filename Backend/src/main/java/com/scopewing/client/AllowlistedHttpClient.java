package com.scopewing.client;

import com.scopewing.config.AppProperties;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Outbound HTTPS client enforcing strict host allowlisting, HTTPS-only scheme,
 * connect/read timeouts, redirect safety, and maximum response size.
 */
@Component
public class AllowlistedHttpClient {

    private static final int ABSOLUTE_MAX_RESPONSE_BYTES = 64 * 1024 * 1024;
    private final HttpClient httpClient;
    private final Set<String> allowedHosts;
    private final Duration readTimeout;
    private final int maxResponseBytes;

    public AllowlistedHttpClient(AppProperties properties) {
        AppProperties.Outbound cfg = properties.outbound();
        int connectMs = cfg != null ? cfg.connectTimeoutMs() : 5000;
        int readMs = cfg != null ? cfg.readTimeoutMs() : 8000;
        this.maxResponseBytes = cfg != null ? cfg.maxResponseBytes() : 2_097_152;
        this.readTimeout = Duration.ofMillis(readMs);
        this.allowedHosts = (cfg != null && cfg.allowedHosts() != null ? cfg.allowedHosts() : java.util.List.<String>of())
                .stream()
                .map(h -> h.toLowerCase(Locale.ROOT).trim())
                .collect(Collectors.toUnmodifiableSet());

        // Disable automatic redirects so a redirect can never bypass the host allowlist.
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public String get(URI uri, String userAgent) throws IOException, InterruptedException {
        HttpResponseData response = getResponse(uri, userAgent, List.of());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Upstream returned HTTP " + response.statusCode());
        }
        return response.body();
    }

    public HttpResponseData getResponse(URI uri, String userAgent, List<String> cookies)
            throws IOException, InterruptedException {
        return getResponse(uri, userAgent, cookies,
                "application/json, application/rss+xml, application/xml, text/xml;q=0.9");
    }

    public HttpResponseData getResponse(URI uri, String userAgent, List<String> cookies, String accept)
            throws IOException, InterruptedException {
        return getResponse(uri, userAgent, cookies, accept, maxResponseBytes);
    }

    public HttpResponseData getResponse(
            URI uri,
            String userAgent,
            List<String> cookies,
            String accept,
            int responseMaxBytes
    ) throws IOException, InterruptedException {
        if (responseMaxBytes < 1 || responseMaxBytes > ABSOLUTE_MAX_RESPONSE_BYTES) {
            throw new IllegalArgumentException("Response size limit must be between 1 byte and 64 MiB.");
        }
        validateUri(uri);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(readTimeout)
                .header("User-Agent", userAgent != null ? userAgent : "ScopeWing/1.0 (Educational Research)")
                .header("Accept", accept != null && !accept.isBlank() ? accept : "*/*");
        if (cookies != null && !cookies.isEmpty()) {
            request.header("Cookie", String.join("; ", cookies));
        }
        HttpResponse<InputStream> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            byte[] bytes = readLimited(body, responseMaxBytes);
            return new HttpResponseData(response.statusCode(),
                    new String(bytes, StandardCharsets.UTF_8),
                    response.headers().allValues("Set-Cookie"));
        }
    }

    public HttpResponseData postJsonResponse(URI uri, String jsonBody, Map<String, String> headers)
            throws IOException, InterruptedException {
        validateUri(uri);
        HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .timeout(readTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json");
        if (headers != null) {
            headers.forEach(request::header);
        }
        HttpResponse<InputStream> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            byte[] bytes = readLimited(body, maxResponseBytes);
            return new HttpResponseData(response.statusCode(),
                    new String(bytes, StandardCharsets.UTF_8),
                    response.headers().allValues("Set-Cookie"));
        }
    }

    public String postJson(URI uri, String jsonBody, String apiKeyHeader) throws IOException, InterruptedException {
        validateUri(uri);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                .timeout(readTimeout)
                .header("Content-Type", "application/json");
        if (apiKeyHeader != null && !apiKeyHeader.isBlank()) {
            builder.header("x-goog-api-key", apiKeyHeader);
        }
        return executeBounded(builder.build());
    }

    public void validateUri(URI uri) {
        if (uri == null || uri.getScheme() == null || uri.getHost() == null) {
            throw new SecurityException("Outbound URI must specify HTTPS scheme and host.");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new SecurityException("Only HTTPS outbound requests are permitted.");
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (!allowedHosts.contains(host)) {
            throw new SecurityException("Outbound host is not allowlisted: " + host);
        }
    }

    public static String sanitizeSafeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme != null && ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
                return uri.toString();
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    private String executeBounded(HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = response.body()) {
            byte[] bytes = readLimited(body, maxResponseBytes);
            String text = new String(bytes, StandardCharsets.UTF_8);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IOException("Upstream returned HTTP " + response.statusCode());
            }
            return text;
        }
    }

    public record HttpResponseData(int statusCode, String body, List<String> setCookieHeaders) {}

    static byte[] readLimited(InputStream inputStream, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int total = 0;
        int read;
        while ((read = inputStream.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                throw new IOException("Upstream response exceeded size limit of " + maxBytes + " bytes.");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }
}
