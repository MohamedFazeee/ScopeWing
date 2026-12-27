package com.scopewing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "scopewing")
public record AppProperties(
        boolean importSyntheticData,
        int rateLimitPerMinute,
        int maxRequestBodyBytes,
        int cacheTtlMinutes,
        Outbound outbound,
        News news,
        Gemini gemini,
        Identity identity,
        Analysis analysis
) {
    public record Outbound(
            int connectTimeoutMs,
            int readTimeoutMs,
            int maxResponseBytes,
            List<String> allowedHosts
    ) {}

    public record News(
            boolean enabled,
            String sebiRssUrl,
            String googleNewsRssBase
    ) {}

    public record Gemini(
            String apiKey,
            String model,
            String apiBaseUrl
    ) {}

    public record Identity(
            double lookalikeThreshold
    ) {}

    public record Analysis(
            int zScoreWindow,
            double zScoreThreshold,
            int atrPeriod,
            int rsiPeriod
    ) {}
}
