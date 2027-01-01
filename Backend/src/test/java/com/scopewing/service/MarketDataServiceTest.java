package com.scopewing.service;

import com.scopewing.client.AngelOneMarketDataClient;
import com.scopewing.client.AngelOneMarketDataClient.AngelQuote;
import com.scopewing.config.AppProperties;
import com.scopewing.dto.MarketCandleDto;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.PriceDailyRepository;
import com.scopewing.service.AngelOneScripService.AngelInstrument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.ArgumentCaptor;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;

@ExtendWith(MockitoExtension.class)
class MarketDataServiceTest {

    @Mock private CompanyRepository companyRepository;
    @Mock private PriceDailyRepository priceRepository;
    @Mock private AngelOneAuthService angelAuthService;
    @Mock private AngelOneScripService angelScripService;
    @Mock private AngelOneMarketDataClient angelMarketDataClient;
    private AppProperties properties;
    private MarketDataService service;

    @BeforeEach
    void setUp() {
        lenient().when(angelAuthService.isConfigured()).thenReturn(true);
        properties = new AppProperties(false, 10, 10240, 15, null, null, null, null, null);
        service = new MarketDataService(
                companyRepository, priceRepository, angelAuthService, angelScripService,
                angelMarketDataClient, new AnomalyAnalysisService(properties)
        );
    }

    @Test
    void malformedSymbolsAreRejectedBeforeUpstreamLookup() {
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getQuote("bad symbol!"));

        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(angelScripService, angelMarketDataClient);
    }

    @Test
    void chartRejectsUnsupportedTimeframeBeforeUpstreamLookup() {
        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getChart("TCS", "2m"));

        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(angelScripService, angelMarketDataClient);
    }

    @Test
    void chartMapsFiveMinuteTimeframeToAngelOneInterval() throws Exception {
        AngelInstrument instrument = equity("TCS-EQ", "Tata Consultancy Services Limited");
        when(angelScripService.find("TCS")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("TCS")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(quote());
        when(angelMarketDataClient.fetchDailyHistory(instrument, "TCS")).thenReturn(List.of());
        when(angelMarketDataClient.fetchCandles(
                org.mockito.ArgumentMatchers.eq(instrument),
                org.mockito.ArgumentMatchers.eq("FIVE_MINUTE"),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(new MarketCandleDto(1_767_586_500L,
                        new BigDecimal("1500.00"), new BigDecimal("1520.00"),
                        new BigDecimal("1480.00"), new BigDecimal("1510.00"), 300L)));

        var result = service.getChart("TCS", "5m");

        assertEquals("5m", result.timeframe());
        assertEquals("FIVE_MINUTE", result.interval());
        assertEquals("1510.00", result.latestPrice().toPlainString());
    }

    @Test
    void intradayChartsRequestSafeIstLookbacksForAngelOneIntervals() throws Exception {
        AngelInstrument instrument = new AngelInstrument(
                "BSE", "99919000", "SENSEX", "SENSEX", "INDEX", "AMXIDX", null);
        when(angelScripService.find("SENSEX")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("SENSEX")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(quote());
        when(angelMarketDataClient.fetchDailyHistory(instrument, "SENSEX")).thenReturn(List.of());
        when(angelMarketDataClient.fetchCandles(any(), any(), any(), any())).thenReturn(List.of());

        for (String timeframe : List.of("1m", "5m", "15m", "1H")) {
            service.getChart("SENSEX", timeframe);
        }

        ArgumentCaptor<String> intervals = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<LocalDateTime> from = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> to = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(angelMarketDataClient, times(4)).fetchCandles(eq(instrument),
                intervals.capture(), from.capture(), to.capture());
        assertEquals(List.of("ONE_MINUTE", "FIVE_MINUTE", "FIFTEEN_MINUTE", "ONE_HOUR"),
                intervals.getAllValues());
        List<Long> lookbackDays = IntStream.range(0, from.getAllValues().size())
                .mapToObj(index -> Duration.between(from.getAllValues().get(index),
                        to.getAllValues().get(index)).toDays())
                .toList();
        assertEquals(List.of(7L, 7L, 7L, 30L), lookbackDays);
    }

    @Test
    void refusesMarketLookupWhenSmartApiCredentialsAreMissing() {
        when(angelAuthService.isConfigured()).thenReturn(false);

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getQuote("TCS"));

        assertEquals(503, error.getStatusCode().value());
        verifyNoInteractions(angelScripService, angelMarketDataClient);
    }

    @Test
    void unknownSymbolsReturnNotFoundInsteadOfSyntheticMarketData() throws Exception {
        when(angelScripService.find("unknown")).thenReturn(Optional.empty());

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getQuote("unknown"));

        assertEquals(404, error.getStatusCode().value());
        verifyNoInteractions(angelMarketDataClient);
    }

    @Test
    void returnsAngelOneQuoteMetricsAndCachesLiveHistory() throws Exception {
        AngelInstrument instrument = equity("TCS-EQ", "Tata Consultancy Services Limited");
        PriceDailyRecord candle = price("TCS", LocalDate.now().minusDays(1), "150.00", 1000);
        when(angelScripService.find("TCS")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("TCS")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(quote());
        when(angelMarketDataClient.fetchDailyHistory(instrument, "TCS")).thenReturn(List.of(candle));

        var first = service.getQuote("TCS");
        var cached = service.getQuote("TCS");

        assertEquals("TCS-EQ", first.symbol());
        assertEquals("NSE", first.exchange());
        assertEquals("LIVE_ANGEL_ONE", first.dataSource());
        assertEquals("Live Market Data", first.source());
        assertEquals(new BigDecimal("1510.00"), first.latestPrice());
        assertEquals(new BigDecimal("1500.00"), first.previousClose());
        assertEquals(new BigDecimal("0.67"), first.changePct());
        assertEquals(new BigDecimal("1490.00"), first.open());
        assertEquals(new BigDecimal("1520.00"), first.dayHigh());
        assertEquals(new BigDecimal("1480.00"), first.dayLow());
        assertEquals(1200L, first.latestVolume());
        assertEquals("HIT", cached.cacheStatus());
        verify(angelMarketDataClient).fetchQuote(instrument);
        verify(companyRepository).insertListingIfAbsent(argThat(company ->
                "TCS".equals(company.symbol())
                        && "ANGEL_LISTING_MATCH".equals(company.status())
                        && "NSE".equals(company.exchange())
                        && !company.synthetic()
        ));
    }

    @Test
    void mapsExchangeSuffixesThroughAngelInstrumentMaster() throws Exception {
        AngelInstrument instrument = new AngelInstrument(
                "BSE", "123", "TATASTEEL-EQ", "Tata Steel Limited", "EQUITY", "EQ", null);
        when(angelScripService.find("TATASTEEL.BO")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("TATASTEEL")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(quote());
        when(angelMarketDataClient.fetchDailyHistory(instrument, "TATASTEEL")).thenReturn(List.of());

        var result = service.getQuote("TATASTEEL.BO");

        assertEquals("TATASTEEL-EQ", result.symbol());
        assertEquals("BSE", result.exchange());
    }

    @Test
    void resolvesFormerCompanyNameToCurrentAngelOneListing() throws Exception {
        AngelInstrument instrument = equity("ETERNAL-EQ", "Eternal Limited");
        when(angelScripService.search("ETERNAL-EQ")).thenReturn(List.of(instrument));
        when(angelScripService.find("ETERNAL-EQ")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("ETERNAL")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(quote());
        when(angelMarketDataClient.fetchDailyHistory(instrument, "ETERNAL")).thenReturn(List.of());

        var suggestions = service.searchCompanies("zomato");
        var quote = service.getQuote("zomato");

        assertEquals("ETERNAL-EQ", suggestions.get(0).symbol());
        assertEquals("Eternal Limited", suggestions.get(0).companyName());
        assertEquals("ETERNAL-EQ", quote.symbol());
        verify(angelScripService).search("ETERNAL-EQ");
        verify(angelMarketDataClient).fetchDailyHistory(instrument, "ETERNAL");
    }

    @Test
    void angelOneQuoteErrorsDoNotFallBackToAnyOtherMarketSource() throws Exception {
        AngelInstrument instrument = equity("INFY-EQ", "Infosys Limited");
        when(angelScripService.find("INFY")).thenReturn(Optional.of(instrument));
        when(angelMarketDataClient.fetchQuote(instrument)).thenThrow(new IOException("offline"));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class, () -> service.getQuote("INFY"));

        assertEquals(502, error.getStatusCode().value());
        verify(angelMarketDataClient, never()).fetchDailyHistory(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void companySuggestionsUseAngelInstrumentMasterOnly() throws Exception {
        when(angelScripService.search("IRCTC")).thenReturn(List.of(equity(
                "IRCTC-EQ", "Indian Railway Catering & Tourism Corporation Limited")));

        var results = service.searchCompanies("IRCTC");

        assertEquals(1, results.size());
        assertEquals("IRCTC-EQ", results.get(0).symbol());
        assertEquals("NSE", results.get(0).exchange());
        verify(angelScripService).search("IRCTC");
    }

    private static AngelInstrument equity(String symbol, String name) {
        return new AngelInstrument("NSE", "123", symbol, name, "EQUITY", "EQ", null);
    }

    private static AngelQuote quote() {
        return new AngelQuote(
                new BigDecimal("1510.00"), new BigDecimal("1500.00"), new BigDecimal("0.67"),
                1200, LocalDate.now(), new BigDecimal("1490.00"), new BigDecimal("1520.00"),
                new BigDecimal("1480.00")
        );
    }

    private static PriceDailyRecord price(String symbol, LocalDate date, String close, long volume) {
        BigDecimal value = new BigDecimal(close);
        return new PriceDailyRecord(symbol, date, value, value, value, value, volume,
                false, "Live Market Data", null);
    }
}
