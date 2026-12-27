package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.client.AllowlistedHttpClient;
import com.scopewing.config.AngelOneProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AngelOneAuthServiceTest {

    @Mock private AllowlistedHttpClient httpClient;

    @Test
    void generatesRfc6238TotpUsingHmacSha1() throws Exception {
        assertEquals("287082", AngelOneAuthService.generateTotp(
                "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", Instant.ofEpochSecond(59)));
    }

    @Test
    void missingCredentialsDoNotAttemptAuthentication() throws Exception {
        AngelOneAuthService service = new AngelOneAuthService(
                httpClient, new ObjectMapper(),
                new AngelOneProperties(null, null, null, null));

        assertFalse(service.isConfigured());
        assertThrows(IOException.class, service::getSession);
        verify(httpClient, never()).postJsonResponse(any(), anyString(), anyMap());
    }

    @Test
    void successfulLoginCachesSessionInMemory() throws Exception {
        AngelOneProperties properties = new AngelOneProperties(
                new AngelOneProperties.Api("test-api-key"),
                new AngelOneProperties.Client("test-client"),
                "test-mpin",
                new AngelOneProperties.Totp("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"));
        AngelOneAuthService service = new AngelOneAuthService(httpClient, new ObjectMapper(), properties);
        when(httpClient.postJsonResponse(any(), anyString(), anyMap())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200,
                        "{\"status\":true,\"data\":{\"jwtToken\":\"header.e30.signature\","
                                + "\"feedToken\":\"test-feed-token\"}}",
                        List.of()));

        var firstSession = service.getSession();
        var cachedSession = service.getSession();

        assertEquals(firstSession, cachedSession);
        assertEquals("test-feed-token", firstSession.feedToken());
        assertTrue(firstSession.expiresAt().isAfter(Instant.now()));
        verify(httpClient).postJsonResponse(any(), anyString(), anyMap());
    }
}
