package com.scopewing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "angel")
public record AngelOneProperties(
        Api api,
        Client client,
        String mpin,
        Totp totp
) {
    public String apiKey() {
        return api == null ? "" : value(api.key());
    }

    public String clientCode() {
        return client == null ? "" : value(client.code());
    }

    public String totpSecret() {
        return totp == null ? "" : value(totp.secret());
    }

    public String mpinValue() {
        return value(mpin);
    }

    private static String value(String value) {
        return value == null ? "" : value.trim();
    }

    public record Api(String key) {}

    public record Client(String code) {}

    public record Totp(String secret) {}
}
