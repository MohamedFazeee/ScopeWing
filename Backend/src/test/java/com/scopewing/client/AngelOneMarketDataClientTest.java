package com.scopewing.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.service.AngelOneAuthService;
import com.scopewing.service.AngelOneScripService.AngelInstrument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import org.mockito.ArgumentCaptor;

@ExtendWith(MockitoExtension.class)
class AngelOneMarketDataClientTest {

    @Mock private AllowlistedHttpClient httpClient;
    @Mock private AngelOneAuthService authService;

    @Test
    void rejectedCandleRequestSurfacesAngelOneErrorCodeAndMessage() throws Exception {
        var session = new AngelOneAuthService.Session("jwt", "feed", Instant.now().plusSeconds(3600));
        when(authService.getSession()).thenReturn(session);
        when(authService.authorizedHeaders(session)).thenReturn(Map.of("Authorization", "Bearer jwt"));
        when(httpClient.postJsonResponse(any(), anyString(), anyMap())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200,
                        "{\"status\":false,\"errorcode\":\"AB1004\",\"message\":\"Invalid token\"}",
                        List.of()));
        AngelOneMarketDataClient client =
                new AngelOneMarketDataClient(httpClient, new ObjectMapper(), authService);
        AngelInstrument instrument = new AngelInstrument(
                "BSE", "99919000", "SENSEX", "SENSEX", "INDEX", "AMXIDX", null);

        IOException error = assertThrows(IOException.class, () -> client.fetchCandles(instrument,
                "FIVE_MINUTE", LocalDateTime.of(2026, 1, 5, 9, 15),
                LocalDateTime.of(2026, 1, 5, 15, 30)));

        assertTrue(error.getMessage().contains("AB1004"));
        assertTrue(error.getMessage().contains("Invalid token"));
    }

    @Test
    void mapsAngelOneQuoteAndDailyCandles() throws Exception {
        var session = new AngelOneAuthService.Session("jwt", "feed", Instant.now().plusSeconds(3600));
        when(authService.getSession()).thenReturn(session);
        when(authService.authorizedHeaders(session)).thenReturn(Map.of("Authorization", "Bearer jwt"));
        when(httpClient.postJsonResponse(any(), anyString(), anyMap())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200,
                        "{\"status\":true,\"data\":{\"fetched\":[{\"symbolToken\":\"123\","
                                + "\"ltp\":\"120.50\",\"open\":\"118.00\",\"high\":\"121.00\","
                                + "\"low\":\"117.00\",\"close\":\"119.00\",\"percentChange\":\"1.26\","
                                + "\"volume\":456}]}}",
                        List.of()),
                new AllowlistedHttpClient.HttpResponseData(200,
                        "{\"status\":true,\"data\":[[\"2026-01-05T09:15:00+05:30\","
                                + "\"118.00\",\"121.00\",\"117.00\",\"120.50\",\"456\"]]}",
                        List.of()));
        AngelOneMarketDataClient client =
                new AngelOneMarketDataClient(httpClient, new ObjectMapper(), authService);
        AngelInstrument instrument = new AngelInstrument(
                "NSE", "123", "INFY-EQ", "Infosys Limited", "EQUITY", "EQ", null);

        var quote = client.fetchQuote(instrument);
        var candles = client.fetchDailyHistory(instrument, "INFY");

        assertEquals("120.50", quote.latestPrice().toPlainString());
        assertEquals("118.00", quote.open().toPlainString());
        assertEquals("121.00", quote.dayHigh().toPlainString());
        assertEquals("117.00", quote.dayLow().toPlainString());
        assertEquals("1.26", quote.changePct().toPlainString());
        assertEquals(456L, quote.volume());
        assertEquals(1, candles.size());
        assertEquals(LocalDate.of(2026, 1, 5), candles.get(0).tradeDate());
        assertEquals("Live Market Data", candles.get(0).sourceName());
    }

    @Test
    void requestsAndParsesIntradayCandleInterval() throws Exception {
        var session = new AngelOneAuthService.Session("jwt", "feed", Instant.now().plusSeconds(3600));
        when(authService.getSession()).thenReturn(session);
        when(authService.authorizedHeaders(session)).thenReturn(Map.of("Authorization", "Bearer jwt"));
        when(httpClient.postJsonResponse(any(), anyString(), anyMap())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200,
                        "{\"status\":true,\"data\":[[\"2026-01-05T09:15:00+05:30\","
                                + "\"118.00\",\"121.00\",\"117.00\",\"120.50\",\"456\"]]}",
                        List.of()));
        AngelOneMarketDataClient client =
                new AngelOneMarketDataClient(httpClient, new ObjectMapper(), authService);
        AngelInstrument instrument = new AngelInstrument(
                "BSE", "99919000", "SENSEX", "SENSEX", "INDEX", "AMXIDX", null);

        var candles = client.fetchCandles(instrument, "FIVE_MINUTE",
                LocalDateTime.of(2026, 1, 5, 9, 15), LocalDateTime.of(2026, 1, 5, 15, 30));

        ArgumentCaptor<String> requestBody = ArgumentCaptor.forClass(String.class);
        verify(httpClient).postJsonResponse(any(), requestBody.capture(), anyMap());
        var request = new ObjectMapper().readTree(requestBody.getValue());
        assertEquals("BSE", request.path("exchange").asText());
        assertEquals("99919000", request.path("symboltoken").asText());
        assertEquals("FIVE_MINUTE", request.path("interval").asText());
        assertEquals("2026-01-05 09:15", request.path("fromdate").asText());
        assertEquals("2026-01-05 15:30", request.path("todate").asText());
        assertEquals(1, candles.size());
        assertEquals("120.50", candles.get(0).close().toPlainString());
    }
}
