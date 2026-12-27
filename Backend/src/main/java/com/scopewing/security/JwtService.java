package com.scopewing.security;

import com.scopewing.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;

@Service
public class JwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtService.class);
    private final JwtProperties properties;
    private final SecretKey signingKey;

    public JwtService(JwtProperties properties, Environment environment) {
        boolean hasConfiguredSecret = properties.secret() != null && !properties.secret().isBlank();
        if (hasConfiguredSecret && properties.secret().getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must contain at least 32 UTF-8 bytes.");
        }
        if (properties.expirationHours() < 1 || properties.expirationHours() > 168) {
            throw new IllegalStateException("JWT_EXPIRATION_HOURS must be between 1 and 168.");
        }
        this.properties = properties;
        if (!hasConfiguredSecret && Arrays.asList(environment.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("JWT_SECRET must be configured when the prod profile is active.");
        }
        this.signingKey = hasConfiguredSecret
                ? Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8))
                : io.jsonwebtoken.Jwts.SIG.HS256.key().build();
        if (!hasConfiguredSecret) {
            log.warn("JWT_SECRET is unset; generated an ephemeral local key. Tokens will be invalidated at restart.");
        }
    }

    public String createToken(String email) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(properties.expirationHours() * 3600)))
                .signWith(signingKey)
                .compact();
    }

    public String getSubject(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return claims.getSubject();
    }
}
