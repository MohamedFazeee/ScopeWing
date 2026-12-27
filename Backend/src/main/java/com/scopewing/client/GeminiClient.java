package com.scopewing.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.config.AppProperties;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Map;

/**
 * Calls Google Gemini API via AllowlistedHttpClient using the x-goog-api-key header.
 * Returns empty when API key is not configured or any error occurs so template fallback runs.
 */
@Component
public class GeminiClient {

    private final AllowlistedHttpClient httpClient;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    public GeminiClient(AllowlistedHttpClient httpClient, AppProperties properties, ObjectMapper objectMapper) {
        this.httpClient = httpClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public boolean isConfigured() {
        return properties.gemini() != null
                && properties.gemini().apiKey() != null
                && !properties.gemini().apiKey().isBlank();
    }

    public String generateSummary(String systemPrompt, String factsPayload) throws Exception {
        if (!isConfigured()) {
            throw new IllegalStateException("GEMINI_API_KEY is not configured.");
        }
        String baseUrl = properties.gemini().apiBaseUrl();
        String model = properties.gemini().model();
        URI uri = URI.create(baseUrl + "/" + model + ":generateContent");

        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of(
                        "parts", List.of(Map.of("text", systemPrompt))
                ),
                "contents", List.of(Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text", factsPayload))
                )),
                "generationConfig", Map.of(
                        "temperature", 0.2,
                        "maxOutputTokens", 280
                )
        );
        String jsonBody = objectMapper.writeValueAsString(body);
        String responseText = httpClient.postJson(uri, jsonBody, properties.gemini().apiKey());
        JsonNode root = objectMapper.readTree(responseText);
        JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText().isBlank()) {
            throw new IllegalStateException("Gemini returned empty summary text.");
        }
        return textNode.asText().trim();
    }
}
