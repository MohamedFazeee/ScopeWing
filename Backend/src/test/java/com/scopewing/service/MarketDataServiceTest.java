package com.scopewing.service;

import com.scopewing.client.YahooFinanceClient;
import com.scopewing.client.YahooFinanceClient.YahooFundamentals;
import com.scopewing.client.YahooFinanceClient.YahooListing;
import com.scopewing.client.YahooFinanceClient.YahooMarketData;
import com.scopewing.client.AngelOneMarketDataClient;
import com.scopewing.client.AngelOneMarketDataClient.AngelQuote;
import com.scopewing.config.AppProperties;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.FundamentalsRecord;
import com.scopewing.model.MarketQuoteCacheRecord;
import com.scopewing.model.PriceDailyRecord;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.FundamentalsRepository;
import com.scopewing.repository.MarketQuoteCacheRepository;
import com.scopewing.repository.PriceDailyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.time.Instant;
import java.time.LocalDate;
import com.scopewing.service.AngelOneScripService.AngelInstrument;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class MarketDataServiceTest {

    @Mock private CompanyRepository companyRepository;
    @Mock private PriceDailyRepository priceRepository;
    @Mock private FundamentalsRepository fundamentalsRepository;
    @Mock private MarketQuoteCacheRepository quoteCacheRepository;
    @Mock private YahooFinanceClient yahooClient;
    @Mock private AngelOneAuthService angelAuthService;
    @Mock private AngelOneScripService angelScripService;
    @Mock private AngelOneMarketDataClient angelMarketDataClient;
    private AppProperties properties;

    @BeforeEach
    void setUp() {
        properties = new AppProperties(false, 10, 10240, 15, null, null, null, null, null);
    }

    @Test
    void unknownSymbolsReturnAnExplicitEmptyPreviewFallbackWithoutUpstreamRequests() throws Exception {
        MarketDataService service = service();
        when(yahooClient.searchListings("unknown")).thenReturn(List.of());

        var quote = service.getQuote("unknown");

        assertEquals("PREVIEW_FALLBACK", quote.dataSource());
        assertEquals("unknown", quote.symbol());
        assertNull(quote.latestPrice());
        assertEquals(List.of(), quote.priceSeries());
        verify(yahooClient).searchListings("unknown");
    }

    @Test
    void malformedSymbolsAreRejectedBeforeDatabaseLookup() throws Exception {
        MarketDataService service = service();

        ResponseStatusException error = org.junit.jupiter.api.Assertions.assertThrows(
                ResponseStatusException.class, () -> service.getQuote("bad symbol!"));

        assertEquals(400, error.getStatusCode().value());
        verifyNoInteractions(companyRepository);
    }

    @Test
    void mapsKnownCompanyNamesAndExchangeSuffixesToSeparateCachedQuotes() throws Exception {
        MarketDataService service = service();
        when(companyRepository.findBySymbol("TATASTEEL")).thenReturn(Optional.empty());
        when(yahooClient.searchListings("Tata Steel")).thenReturn(List.of(
                new YahooListing("TATASTEEL.NS", "TATASTEEL", "Tata Steel Limited", "NSE")));
        when(yahooClient.searchListings("TATASTEEL.BO")).thenReturn(List.of(
                new YahooListing("TATASTEEL.BO", "TATASTEEL", "Tata Steel Limited", "BSE")));
        when(priceRepository.findBySymbolOrderByDateAsc("TATASTEEL")).thenReturn(List.of());
        List<PriceDailyRecord> history = List.of(
                price("TATASTEEL", LocalDate.of(2025, 1, 2), "100.00", 1000),
                price("TATASTEEL", LocalDate.of(2025, 1, 3), "102.00", 1500));
        when(yahooClient.fetchMarketData(any())).thenReturn(new YahooMarketData(
                history, new BigDecimal("103.00"), new BigDecimal("100.00"), 1800,
                LocalDate.of(2025, 1, 3)));

        var first = service.getQuote("Tata Steel");
        var cached = service.getQuote("TATASTEEL");
        var bse = service.getQuote("TATASTEEL.BO");

        assertEquals("TATASTEEL", first.symbol());
        assertEquals("NSE", first.exchange());
        assertEquals("LIVE_YAHOO", first.dataSource());
        assertEquals(new BigDecimal("103.00"), first.latestPrice());
        assertEquals(new BigDecimal("3.00"), first.changePct());
        assertEquals(1800L, first.latestVolume());
        assertEquals("HIT", cached.cacheStatus());
        assertEquals("BSE", bse.exchange());
        verify(yahooClient, times(2)).fetchMarketData(any());
    }

    @Test
    void fallsBackToPreviewWhenYahooCannotReturnARecognizedTicker() throws Exception {
        MarketDataService service = service();
        when(companyRepository.findBySymbol("INFOSYS")).thenReturn(Optional.empty());
        when(yahooClient.searchListings("Infosys")).thenReturn(List.of(
                new YahooListing("INFY.NS", "INFY", "Infosys Limited", "NSE")));
        when(priceRepository.findBySymbolOrderByDateAsc("INFY")).thenReturn(List.of());
        when(yahooClient.fetchMarketData(any())).thenThrow(new java.io.IOException("offline"));

        var quote = service.getQuote("Infosys");

        assertEquals("PREVIEW_FALLBACK", quote.dataSource());
        assertNull(quote.latestPrice());
        assertEquals("INFY", quote.symbol());
    }

    @Test
    void servesSyntheticCsvHistoryAsLabeledPreviewWithoutCallingYahoo() {
        MarketDataService service = service();
        CompanyRecord synthetic = new CompanyRecord("SYNTHALPHA", null, "SynthAlpha Demo Industries Limited",
                "NSE", "LISTED", true, "SYNTHETIC_TEST_DATA", null, Instant.EPOCH);
        when(companyRepository.findBySymbol("SYNTHALPHA")).thenReturn(Optional.of(synthetic));
        when(priceRepository.findBySymbolOrderByDateAsc("SYNTHALPHA")).thenReturn(List.of(
                new PriceDailyRecord("SYNTHALPHA", LocalDate.of(2025, 1, 3),
                        new BigDecimal("10"), new BigDecimal("11"), new BigDecimal("9"),
                        new BigDecimal("10"), 100, true, "SYNTHETIC_TEST_DATA", null)
        ));

        var quote = service.getQuote("SYNTHALPHA");

        assertEquals("PREVIEW_FALLBACK", quote.dataSource());
        assertEquals(new BigDecimal("10"), quote.latestPrice());
        verifyNoInteractions(yahooClient);
    }

    @Test
    void companySuggestionsReturnLiveIndianListings() throws Exception {
        MarketDataService service = service();
        when(yahooClient.searchListings("IRCTC")).thenReturn(List.of(
                new YahooListing("IRCTC.NS", "IRCTC", "Indian Railway Catering & Tourism Corporation Limited", "NSE")));

        var results = service.searchCompanies("IRCTC");

        assertEquals(1, results.size());
        assertEquals("IRCTC.NS", results.get(0).symbol());
        assertEquals("NSE", results.get(0).exchange());
    }

    @Test
    void formerZomatoNameSearchesAndLoadsTheCurrentEternalListing() throws Exception {
        MarketDataService service = service();
        when(yahooClient.searchListings("ETERNAL.NS")).thenReturn(List.of(
                new YahooListing("ETERNAL.NS", "ETERNAL", "Eternal Limited", "NSE")));
        when(companyRepository.findBySymbol("ETERNAL")).thenReturn(Optional.empty());
        when(priceRepository.findBySymbolOrderByDateAsc("ETERNAL")).thenReturn(List.of());
        PriceDailyRecord historyPoint = price("ETERNAL", LocalDate.of(2025, 1, 3), "220.00", 1800);
        when(yahooClient.fetchMarketData(any())).thenReturn(new YahooMarketData(
                List.of(historyPoint), new BigDecimal("220.00"), new BigDecimal("215.00"), 1800,
                historyPoint.tradeDate()));

        var suggestions = service.searchCompanies("zomato");
        var quote = service.getQuote("zomato");

        assertEquals("ETERNAL.NS", suggestions.get(0).symbol());
        assertEquals("Eternal Limited", suggestions.get(0).companyName());
        assertEquals("ETERNAL", quote.symbol());
        assertEquals("Eternal Limited", quote.companyName());
        assertEquals("LIVE_YAHOO", quote.dataSource());
        verify(yahooClient, times(2)).searchListings("ETERNAL.NS");
    }

    @Test
    void etfQuoteIsLiveAndDoesNotRequestEquityFundamentals() throws Exception {
        MarketDataService service = service();
        when(companyRepository.findBySymbol("NIFTYBEES")).thenReturn(Optional.empty());
        when(yahooClient.searchListings("NIFTYBEES.NS")).thenReturn(List.of(
                new YahooListing("NIFTYBEES.NS", "NIFTYBEES", "Nippon India ETF Nifty 50 BeES",
                        "NSE", "ETF")));
        when(priceRepository.findBySymbolOrderByDateAsc("NIFTYBEES")).thenReturn(List.of());
        PriceDailyRecord historyPoint = price("NIFTYBEES", LocalDate.of(2025, 1, 3), "280.00", 1800);
        when(yahooClient.fetchMarketData(any())).thenReturn(new YahooMarketData(
                List.of(historyPoint), new BigDecimal("280.00"), new BigDecimal("278.00"), 1800,
                historyPoint.tradeDate()));

        var quote = service.getQuote("NIFTYBEES.NS");

        assertEquals("LIVE_YAHOO", quote.dataSource());
        assertEquals("ETF", quote.assetType());
        assertNull(quote.fundamentals());
        verifyNoInteractions(fundamentalsRepository);
    }

    @Test
    void resolvedYahooListingIsStoredWithoutClaimingExchangeVerification() throws Exception {
        MarketDataService service = service();
        when(companyRepository.findBySymbol("IRCTC")).thenReturn(Optional.empty());
        when(yahooClient.searchListings("IRCTC.NS")).thenReturn(List.of(
                new YahooListing("IRCTC.NS", "IRCTC", "Indian Railway Catering & Tourism Corporation Limited", "NSE")));
        when(priceRepository.findBySymbolOrderByDateAsc("IRCTC")).thenReturn(List.of());
        PriceDailyRecord historyPoint = price("IRCTC", LocalDate.of(2025, 1, 3), "103.00", 1800);
        when(yahooClient.fetchMarketData(any())).thenReturn(new YahooMarketData(
                List.of(historyPoint), new BigDecimal("103.00"), new BigDecimal("100.00"), 1800,
                historyPoint.tradeDate()));

        var quote = service.getQuote("IRCTC.NS");

        assertEquals("LIVE_YAHOO", quote.dataSource());
        verify(companyRepository).insertYahooListingIfAbsent(argThat(company ->
                "IRCTC".equals(company.symbol())
                        && "YAHOO_LISTING_MATCH".equals(company.status())
                        && "NSE".equals(company.exchange())
                        && !company.synthetic()
        ));
    }

    @Test
    void usesFreshMysqlFundamentalsWithoutCallingYahoo() throws Exception {
        MarketDataService service = service();
        CompanyRecord company = new CompanyRecord("INFY", null, "Infosys Limited", "NSE",
                "YAHOO_LISTING_MATCH", false, "Yahoo Finance Symbol Search", null, Instant.EPOCH);
        when(companyRepository.findBySymbol("INFY")).thenReturn(Optional.of(company));
        when(priceRepository.findBySymbolOrderByDateAsc("INFY")).thenReturn(List.of(
                price("INFY", LocalDate.of(2025, 1, 3), "1490.00", 1000)));
        when(quoteCacheRepository.findBySymbol("INFY")).thenReturn(Optional.of(
                new MarketQuoteCacheRecord("INFY", new BigDecimal("1510.00"), new BigDecimal("1500.00"),
                        1200, LocalDate.of(2025, 1, 3), "https://finance.yahoo.com/quote/INFY.NS/",
                        Instant.now())));
        when(fundamentalsRepository.findBySymbolAndPeriod("INFY", "YAHOO_CURRENT")).thenReturn(
                Optional.of(new FundamentalsRecord("INFY", "YAHOO_CURRENT",
                        new BigDecimal("123450.00"), new BigDecimal("20.50"), new BigDecimal("5.25"),
                        new BigDecimal("0.08"), new BigDecimal("22.00"), null, null,
                        "Yahoo Finance", "https://finance.yahoo.com/quote/INFY.NS/",
                        false, Instant.now().minusSeconds(600))));

        var quote = service.getQuote("INFY");

        assertEquals("LIVE_YAHOO", quote.dataSource());
        assertEquals(new BigDecimal("1510.00"), quote.latestPrice());
        assertEquals(new BigDecimal("0.67"), quote.changePct());
        assertEquals(1200L, quote.latestVolume());
        assertEquals(new BigDecimal("1234500000000.00"), quote.fundamentals().marketCap());
        assertEquals(new BigDecimal("20.50"), quote.fundamentals().peRatio());
        assertEquals(new BigDecimal("0.08"), quote.fundamentals().debtToEquity());
        verify(yahooClient, never()).fetchMarketData(any());
        verify(yahooClient, never()).fetchFundamentals(any());
    }

    @Test
    void persistsFreshYahooFundamentalsInCroresForTheMysqlCache() throws Exception {
        MarketDataService service = service();
        CompanyRecord company = new CompanyRecord("INFY", null, "Infosys Limited", "NSE",
                "YAHOO_LISTING_MATCH", false, "Yahoo Finance Symbol Search", null, Instant.EPOCH);
        when(companyRepository.findBySymbol("INFY")).thenReturn(Optional.of(company));
        when(priceRepository.findBySymbolOrderByDateAsc("INFY")).thenReturn(List.of());
        when(yahooClient.fetchMarketData(any())).thenReturn(new YahooMarketData(
                List.of(price("INFY", LocalDate.of(2025, 1, 3), "1500.00", 1200)),
                new BigDecimal("1500.00"), new BigDecimal("1490.00"), 1200,
                LocalDate.of(2025, 1, 3)));
        when(yahooClient.fetchFundamentals(any())).thenReturn(
                new YahooFundamentals(new BigDecimal("1000000000000"), new BigDecimal("20.50"),
                        new BigDecimal("5.25"), new BigDecimal("22.00"), new BigDecimal("0.08")));

        var quote = service.getQuote("INFY");

        assertEquals(new BigDecimal("1000000000000"), quote.fundamentals().marketCap());
        verify(fundamentalsRepository).upsert(argThat(record ->
                "YAHOO_CURRENT".equals(record.periodLabel())
                        && new BigDecimal("100000.00").compareTo(record.marketCapCr()) == 0
                        && "Yahoo Finance".equals(record.sourceName())
                        && !record.synthetic()
        ));
        verify(quoteCacheRepository).upsert(argThat(record ->
                "INFY".equals(record.symbol())
                        && new BigDecimal("1500.00").compareTo(record.latestPrice()) == 0
                        && new BigDecimal("1490.00").compareTo(record.previousClose()) == 0
                        && record.latestVolume() == 1200
        ));
    }

    @Test
    void usesAngelOneForEquityQuotesAndYahooOnlyForFundamentals() throws Exception {
        MarketDataService service = angelService();
        AngelInstrument instrument = new AngelInstrument(
                "NSE", "123", "INFY-EQ", "Infosys Limited", "EQUITY", "EQ", null);
        PriceDailyRecord candle = price("INFY", LocalDate.now().minusDays(1), "1490.00", 1000);
        when(angelScripService.find("INFY")).thenReturn(Optional.of(instrument));
        when(priceRepository.findBySymbolOrderByDateAsc("INFY")).thenReturn(List.of());
        when(angelMarketDataClient.fetchQuote(instrument)).thenReturn(new AngelQuote(
                new BigDecimal("1510.00"), new BigDecimal("1500.00"),
                new BigDecimal("0.67"), 1200, LocalDate.now()));
        when(angelMarketDataClient.fetchDailyHistory(instrument, "INFY")).thenReturn(List.of(candle));
        when(fundamentalsRepository.findBySymbolAndPeriod("INFY", "YAHOO_CURRENT"))
                .thenReturn(Optional.empty());
        when(yahooClient.fetchFundamentals(any())).thenReturn(new YahooFundamentals(
                new BigDecimal("1000000000000"), new BigDecimal("20.50"),
                new BigDecimal("5.25"), new BigDecimal("22.00"), new BigDecimal("0.08")));

        var quote = service.getQuote("INFY");

        assertEquals("LIVE_ANGEL_ONE", quote.dataSource());
        assertEquals("Angel One SmartAPI", quote.source());
        assertEquals(new BigDecimal("1510.00"), quote.latestPrice());
        assertEquals(new BigDecimal("20.50"), quote.fundamentals().peRatio());
        verify(yahooClient, never()).fetchMarketData(any());
        verify(yahooClient).fetchFundamentals(any());
    }

    @Test
    void companySearchUsesAngelInstrumentMasterResultsAndKeepsSegmentTypes() throws Exception {
        MarketDataService service = angelService();
        when(angelScripService.search("GOLD")).thenReturn(List.of(new AngelInstrument(
                "MCX", "789", "GOLD26JUNFUT", "GOLD", "MCX", "FUTCOM",
                LocalDate.of(2026, 6, 25))));

        var results = service.searchCompanies("GOLD");

        assertEquals(1, results.size());
        assertEquals("GOLD26JUNFUT", results.get(0).symbol());
        assertEquals("MCX", results.get(0).assetType());
        verify(yahooClient, never()).searchListings(anyString());
    }

    private MarketDataService service() {
        return new MarketDataService(companyRepository, priceRepository, fundamentalsRepository,
                quoteCacheRepository, yahooClient, new AnomalyAnalysisService(properties), properties);
    }

    private MarketDataService angelService() {
        when(angelAuthService.isConfigured()).thenReturn(true);
        return new MarketDataService(companyRepository, priceRepository, fundamentalsRepository,
                quoteCacheRepository, yahooClient, new AnomalyAnalysisService(properties),
                angelAuthService, angelScripService, angelMarketDataClient, properties);
    }

    private static PriceDailyRecord price(String symbol, LocalDate date, String close, long volume) {
        BigDecimal value = new BigDecimal(close);
        return new PriceDailyRecord(symbol, date, value, value, value, value, volume,
                false, "Yahoo Finance", "https://finance.yahoo.com/quote/" + symbol + ".NS/");
    }
}
