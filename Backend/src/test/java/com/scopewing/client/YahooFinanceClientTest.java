package com.scopewing.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.model.CompanyRecord;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.net.http.HttpTimeoutException;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

class YahooFinanceClientTest {

    @Test
    void mapsExchangeListingsToYahooMarketSuffixes() {
        assertEquals("SAMPLE.NS", YahooFinanceClient.toYahooSymbol(company("NSE")));
        assertEquals("SAMPLE.BO", YahooFinanceClient.toYahooSymbol(company("BSE")));
    }

    @Test
    void requestsOneMonthOfDailyBarsWithBrowserUserAgent() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, """
                {"chart":{"result":[{"meta":{"exchangeTimezoneName":"Asia/Kolkata",
                  "regularMarketPrice":1.75,"chartPreviousClose":1.25,
                  "regularMarketVolume":125,"regularMarketTime":1735862400},
                  "timestamp":[1735862400],"indicators":{"quote":[
                  {"open":[1.0],"high":[2.0],"low":[0.5],"close":[1.5],"volume":[100]}
                ]}}],"error":null}}
                """, List.of()));
        YahooFinanceClient client = new YahooFinanceClient(httpClient, new ObjectMapper());

        var marketData = client.fetchMarketData(company("NSE"));

        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        ArgumentCaptor<String> userAgent = ArgumentCaptor.forClass(String.class);
        verify(httpClient).getResponse(uri.capture(), userAgent.capture(), anyList(),
                eq("application/json, */*;q=0.9"));
        assertTrue(uri.getValue().toString().contains("range=1mo&interval=1d"));
        assertTrue(userAgent.getValue().startsWith("Mozilla/5.0"));
        assertEquals(1, marketData.history().size());
        assertEquals(1.75, marketData.latestPrice().doubleValue());
        assertEquals(1.25, marketData.previousClose().doubleValue());
        assertEquals(125L, marketData.latestVolume());
    }

    @Test
    void searchesIndianEquitiesEtfsIndicesAndGoldFutures() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, """
                {"quotes":[
                  {"symbol":"IRCTC.NS","quoteType":"EQUITY","longname":"Indian Railway Catering Corporation"},
                  {"symbol":"IRCTC.BO","quoteType":"EQUITY","shortname":"IRCTC"},
                  {"symbol":"GOLDBEES.NS","quoteType":"EQUITY","shortname":"Nippon India ETF Gold BeES"},
                  {"symbol":"^NSEI","quoteType":"INDEX","shortname":"Nifty 50"},
                  {"symbol":"GC=F","quoteType":"FUTURE","shortname":"Gold"},
                  {"symbol":"AAPL","quoteType":"EQUITY","shortname":"Apple"}
                ]}
                """, List.of()));

        List<YahooFinanceClient.YahooListing> results =
                new YahooFinanceClient(httpClient, new ObjectMapper()).searchListings("IRCTC");

        assertEquals(5, results.size());
        assertEquals(List.of("IRCTC.NS", "IRCTC.BO", "GOLDBEES.NS", "^NSEI", "GC=F"),
                results.stream().map(YahooFinanceClient.YahooListing::yahooSymbol).toList());
        assertEquals(List.of("EQUITY", "EQUITY", "ETF", "INDEX", "COMMODITY"),
                results.stream().map(YahooFinanceClient.YahooListing::assetType).toList());
        assertEquals("NSE", results.get(2).exchange());
        assertEquals("NSE", results.get(3).exchange());
        assertEquals("COMMODITY", results.get(4).exchange());
        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        verify(httpClient).getResponse(uri.capture(), anyString(), anyList(),
                eq("application/json, */*;q=0.9"));
        assertTrue(uri.getValue().toString().contains("quotesCount=10&newsCount=0"));
    }

    @Test
    void preservesYahooSymbolsForIndicesAndCommodityQuotes() {
        assertEquals("^NSEI", YahooFinanceClient.toYahooSymbol(new CompanyRecord(
                "^NSEI", null, "Nifty 50", "NSE", "YAHOO_NON_EQUITY_MATCH",
                false, "Yahoo Finance INDEX Symbol Search", null, Instant.EPOCH)));
        assertEquals("GC=F", YahooFinanceClient.toYahooSymbol(new CompanyRecord(
                "GC=F", null, "Gold", "COMEX", "YAHOO_NON_EQUITY_MATCH",
                false, "Yahoo Finance COMMODITY Symbol Search", null, Instant.EPOCH)));
    }

    @Test
    void resolvesTickerDirectlyFromValidatedYahooChartWhenSearchMissesIt() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, "{\"quotes\":[]}", List.of()),
                new AllowlistedHttpClient.HttpResponseData(200, """
                        {"chart":{"result":[{"meta":{"symbol":"LT.NS","instrumentType":"EQUITY",
                          "longName":"Larsen & Toubro Limited"}}],"error":null}}
                        """, List.of()));

        List<YahooFinanceClient.YahooListing> results =
                new YahooFinanceClient(httpClient, new ObjectMapper()).searchListings("LT");

        assertEquals(1, results.size());
        assertEquals("LT.NS", results.get(0).yahooSymbol());
        assertEquals("NSE", results.get(0).exchange());
        assertEquals("Larsen & Toubro Limited", results.get(0).companyName());
        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        verify(httpClient, times(2)).getResponse(uri.capture(), anyString(), anyList(),
                eq("application/json, */*;q=0.9"));
        assertTrue(uri.getAllValues().get(0).toString().contains("/finance/search"));
        assertTrue(uri.getAllValues().get(1).toString().contains("/chart/LT.NS"));
    }

    @Test
    void recognizesIndianEtfFromYahooNameWhenQuoteTypeIsEquity() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, """
                        {"quotes":[{"symbol":"NIFTYBEES.NS","quoteType":"EQUITY",
                          "longname":"Nippon India ETF Nifty 50 BeES","exchDisp":"NSE"}]}
                        """, List.of()));

        var results = new YahooFinanceClient(httpClient, new ObjectMapper()).searchListings("NIFTYBEES");

        assertEquals(1, results.size());
        assertEquals("ETF", results.get(0).assetType());
    }

    @Test
    void reportsYahooRateLimitStatusForSearchFailures() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString()))
                .thenReturn(new AllowlistedHttpClient.HttpResponseData(429, "rate limited", List.of()));

        java.io.IOException error = org.junit.jupiter.api.Assertions.assertThrows(
                java.io.IOException.class,
                () -> new YahooFinanceClient(httpClient, new ObjectMapper()).searchListings("IRCTC"));

        assertTrue(error.getMessage().contains("HTTP 429"));
    }

    @Test
    void preservesTimeoutDetailsForYahooSearchFailures() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString()))
                .thenThrow(new HttpTimeoutException("request timed out"));

        HttpTimeoutException error = org.junit.jupiter.api.Assertions.assertThrows(
                HttpTimeoutException.class,
                () -> new YahooFinanceClient(httpClient, new ObjectMapper()).searchListings("IRCTC"));

        assertEquals("request timed out", error.getMessage());
    }

    @Test
    void usesYahooCookieAndCrumbForLiveFundamentals() throws Exception {
        AllowlistedHttpClient httpClient = mock(AllowlistedHttpClient.class);
        when(httpClient.getResponse(any(URI.class), anyString(), anyList())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(404, "", List.of("A1S=initial; Path=/")),
                new AllowlistedHttpClient.HttpResponseData(200, "crumb-value",
                        List.of("A1S=rotated; Path=/", "B=token; Path=/"))
        );
        when(httpClient.getResponse(any(URI.class), anyString(), anyList(), anyString())).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, """
                        {"quoteSummary":{"result":[{
                          "summaryDetail":{"marketCap":{"raw":1000000000},"trailingPE":{"raw":12.5}},
                          "defaultKeyStatistics":{"priceToBook":{"raw":1.7}},
                          "financialData":{"returnOnEquity":{"raw":0.15},"debtToEquity":{"raw":42.0}}
                        }],"error":null}}
                        """, List.of()));
        when(httpClient.getResponse(argThat(request -> request.toString().contains("getcrumb")),
                anyString(), anyList(), eq("text/plain, */*;q=0.9"))).thenReturn(
                new AllowlistedHttpClient.HttpResponseData(200, "crumb-value",
                        List.of("A1S=rotated; Path=/", "B=token; Path=/")));

        var fundamentals = new YahooFinanceClient(httpClient, new ObjectMapper())
                .fetchFundamentals(company("NSE"));

        assertEquals(1000000000.0, fundamentals.marketCap().doubleValue());
        assertEquals(12.5, fundamentals.peRatio().doubleValue());
        assertEquals(1.7, fundamentals.pbRatio().doubleValue());
        assertEquals(15.0, fundamentals.roePct().doubleValue());
        assertEquals(0.42, fundamentals.debtToEquity().doubleValue());
        ArgumentCaptor<URI> uri = ArgumentCaptor.forClass(URI.class);
        verify(httpClient).getResponse(uri.capture(), anyString(), anyList());
        assertTrue(uri.getValue().toString().contains("fc.yahoo.com"));
        verify(httpClient).getResponse(argThat(request -> request.toString().contains("getcrumb")),
                anyString(), anyList(), eq("text/plain, */*;q=0.9"));
        verify(httpClient).getResponse(argThat(request -> request.toString().contains("crumb=crumb-value")),
                anyString(), eq(List.of("A1S=rotated", "B=token")), eq("application/json, */*;q=0.9"));
        verify(httpClient).getResponse(argThat(request -> request.toString().contains("quoteSummary")),
                anyString(), eq(List.of("A1S=rotated", "B=token")), eq("application/json, */*;q=0.9"));
    }

    private static CompanyRecord company(String exchange) {
        return new CompanyRecord("SAMPLE", null, "Sample Company", exchange,
                "LISTED", false, "TEST", null, Instant.EPOCH);
    }
}
