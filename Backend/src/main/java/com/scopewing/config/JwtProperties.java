package com.scopewing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "scopewing.jwt")
public record JwtProperties(String secret, long expirationHours) {}
