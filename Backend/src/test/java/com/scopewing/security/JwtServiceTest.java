package com.scopewing.security;

import com.scopewing.config.JwtProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    @Test
    void signsAndVerifiesSubjectWithConfiguredSecret() {
        JwtService service = new JwtService(new JwtProperties(
                "test-secret-with-more-than-thirty-two-bytes", 12), new StandardEnvironment());

        assertEquals("investor@example.com",
                service.getSubject(service.createToken("investor@example.com")));
    }

    @Test
    void rejectsShortSigningSecretsAtStartup() {
        assertThrows(IllegalStateException.class,
                () -> new JwtService(new JwtProperties("too-short", 12), new StandardEnvironment()));
    }

    @Test
    void productionProfileRequiresAnExplicitSigningSecret() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.setActiveProfiles("prod");

        assertThrows(IllegalStateException.class,
                () -> new JwtService(new JwtProperties("", 12), environment));
    }
}
