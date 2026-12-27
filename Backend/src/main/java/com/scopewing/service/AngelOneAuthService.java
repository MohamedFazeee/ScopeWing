package com.scopewing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.client.AllowlistedHttpClient;
import com.scopewing.config.AngelOneProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.security.GeneralSecurityException;

@Service
public class AngelOneAuthService {

    private static final Logger log = LoggerFactory.getLogger(AngelOneAuthService.class);
    private static final URI LOGIN_URI = URI.create(
            "https://apiconnect.angelone.in/rest/auth/angelbroking/user/v1/loginByPassword");
    private static final Duration SESSION_TTL = Duration.ofHours(8);
    private static final long TOTP_STEP_SECONDS = 30;
    private static final int TOTP_DIGITS = 6;

    private final AllowlistedHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final AngelOneProperties properties;
    private volatile Session session;

    public AngelOneAuthService(
            AllowlistedHttpClient httpClient,
            ObjectMapper objectMapper,
            AngelOneProperties properties
    ) {
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
        this.properties = properties;
        if (!isConfigured()) {
            log.info("Live market data credentials are missing; market quote and search endpoints are unavailable.");
        }
    }

    public boolean isConfigured() {
        return !properties.apiKey().isBlank()
                && !properties.clientCode().isBlank()
                && !properties.mpinValue().isBlank()
                && !properties.totpSecret().isBlank();
    }

    public Session getSession() throws IOException, InterruptedException {
        Session current = session;
        Instant now = Instant.now();
        if (current != null && current.expiresAt().isAfter(now.plusSeconds(30))) {
            return current;
        }
        synchronized (this) {
            current = session;
            now = Instant.now();
            if (current != null && current.expiresAt().isAfter(now.plusSeconds(30))) {
                return current;
            }
            return authenticate(now);
        }
    }

    public Map<String, String> authorizedHeaders(Session current) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + current.jwtToken());
        headers.put("X-PrivateKey", properties.apiKey());
        headers.put("X-UserType", "USER");
        headers.put("X-SourceID", "WEB");
        headers.put("X-ClientLocalIP", "127.0.0.1");
        headers.put("X-ClientPublicIP", "127.0.0.1");
        headers.put("X-MACAddress", "00:00:00:00:00:00");
        return headers;
    }

    private Session authenticate(Instant now) throws IOException, InterruptedException {
        if (!isConfigured()) {
            throw new IOException("Angel One SmartAPI credentials are not configured.");
        }
        String requestBody = objectMapper.writeValueAsString(Map.of(
                "clientcode", properties.clientCode(),
                "password", properties.mpinValue(),
                "totp", generateTotp(properties.totpSecret(), now)
        ));
        AllowlistedHttpClient.HttpResponseData response =
                httpClient.postJsonResponse(LOGIN_URI, requestBody, Map.of(
                        "X-PrivateKey", properties.apiKey(),
                        "X-UserType", "USER",
                        "X-SourceID", "WEB",
                        "X-ClientLocalIP", "127.0.0.1",
                        "X-ClientPublicIP", "127.0.0.1",
                        "X-MACAddress", "00:00:00:00:00:00"
                ));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("Angel One SmartAPI login returned HTTP {}.", response.statusCode());
            throw new IOException("Angel One SmartAPI login returned HTTP " + response.statusCode() + ".");
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode data = root.path("data");
        String jwtToken = data.path("jwtToken").asText("");
        String feedToken = data.path("feedToken").asText("");
        if (!root.path("status").asBoolean(false) || jwtToken.isBlank() || feedToken.isBlank()) {
            String message = root.path("message").asText("The response did not contain a valid session.");
            log.warn("Angel One SmartAPI login was rejected: {}", message);
            throw new IOException("Angel One SmartAPI login failed: " + message);
        }

        Instant expiresAt = jwtExpiry(jwtToken).orElse(now.plus(SESSION_TTL));
        session = new Session(jwtToken, feedToken, expiresAt);
        log.info("Angel One SmartAPI session authenticated and cached in memory.");
        return session;
    }

    static String generateTotp(String base32Secret, Instant time) throws IOException {
        byte[] key = decodeBase32(base32Secret);
        long counter = time.getEpochSecond() / TOTP_STEP_SECONDS;
        byte[] hash;
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            hash = mac.doFinal(ByteBuffer.allocate(Long.BYTES).putLong(counter).array());
        } catch (GeneralSecurityException ex) {
            throw new IOException("Could not generate the Angel One time-based code.", ex);
        }

        int offset = hash[hash.length - 1] & 0x0f;
        int binary = ((hash[offset] & 0x7f) << 24)
                | ((hash[offset + 1] & 0xff) << 16)
                | ((hash[offset + 2] & 0xff) << 8)
                | (hash[offset + 3] & 0xff);
        int modulus = (int) Math.pow(10, TOTP_DIGITS);
        return String.format(Locale.ROOT, "%0" + TOTP_DIGITS + "d", binary % modulus);
    }

    private static byte[] decodeBase32(String encoded) throws IOException {
        String input = encoded == null ? "" : encoded.replaceAll("\\s", "")
                .replace("=", "").toUpperCase(Locale.ROOT);
        if (input.isEmpty()) {
            throw new IOException("Angel One TOTP secret is empty.");
        }
        List<Byte> output = new ArrayList<>();
        int buffer = 0;
        int bitsInBuffer = 0;
        for (int i = 0; i < input.length(); i++) {
            char character = input.charAt(i);
            int value = character >= 'A' && character <= 'Z'
                    ? character - 'A'
                    : character >= '2' && character <= '7' ? character - '2' + 26 : -1;
            if (value < 0) {
                throw new IOException("Angel One TOTP secret is not valid Base32.");
            }
            buffer = (buffer << 5) | value;
            bitsInBuffer += 5;
            if (bitsInBuffer >= 8) {
                bitsInBuffer -= 8;
                output.add((byte) ((buffer >> bitsInBuffer) & 0xff));
                buffer &= (1 << bitsInBuffer) - 1;
            }
        }
        byte[] decoded = new byte[output.size()];
        for (int i = 0; i < output.size(); i++) {
            decoded[i] = output.get(i);
        }
        return decoded;
    }

    private static java.util.Optional<Instant> jwtExpiry(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length < 2) return java.util.Optional.empty();
            JsonNode claims = new ObjectMapper().readTree(
                    Base64.getUrlDecoder().decode(parts[1].getBytes(StandardCharsets.UTF_8)));
            long expiration = claims.path("exp").asLong(0);
            return expiration > 0 ? java.util.Optional.of(Instant.ofEpochSecond(expiration))
                    : java.util.Optional.empty();
        } catch (IllegalArgumentException | IOException ex) {
            return java.util.Optional.empty();
        }
    }

    public record Session(String jwtToken, String feedToken, Instant expiresAt) {
        @Override
        public String toString() {
            return "AngelOneSession[expiresAt=" + expiresAt + "]";
        }
    }
}
