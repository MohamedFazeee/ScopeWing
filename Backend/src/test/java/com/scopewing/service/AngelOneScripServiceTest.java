package com.scopewing.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AngelOneScripServiceTest {

    @Test
    void canonicalIndexAliasesUseAngelOneExchangeAndTokens() throws Exception {
        AngelOneScripService service = new AngelOneScripService(null, new ObjectMapper());

        var nifty = service.find("NIFTY");
        var nifty50 = service.find("NIFTY 50");
        var bankNifty = service.find("BANKNIFTY");
        var sensex = service.find("SENSEX");

        assertEquals("NSE", nifty.orElseThrow().exchange());
        assertEquals("99926000", nifty.orElseThrow().token());
        assertEquals(nifty, nifty50);
        assertEquals("NSE", bankNifty.orElseThrow().exchange());
        assertEquals("99926009", bankNifty.orElseThrow().token());
        assertEquals("BSE", sensex.orElseThrow().exchange());
        assertEquals("99919000", sensex.orElseThrow().token());
    }

    @Test
    void parsesSupportedEquitiesEtfsIndicesFuturesAndCommodities() throws Exception {
        String master = """
                [
                  {"exch_seg":"NSE","token":"1","symbol":"INFY-EQ","name":"INFOSYS LTD","instrumenttype":"EQ"},
                  {"exch_seg":"NSE","token":"2","symbol":"NIFTYBEES-EQ","name":"NIPPON INDIA ETF NIFTY 50 BEES","instrumenttype":"EQ"},
                  {"exch_seg":"NSE","token":"3","symbol":"NIFTY 50","name":"NIFTY 50","instrumenttype":"AMXIDX"},
                  {"exch_seg":"NFO","token":"4","symbol":"NIFTY26JUNFUT","name":"NIFTY","instrumenttype":"FUTIDX","expiry":"25JUN2026"},
                  {"exch_seg":"MCX","token":"5","symbol":"GOLD26JUNFUT","name":"GOLD","instrumenttype":"FUTCOM","expiry":"25JUN2026"},
                  {"exch_seg":"MCX","token":"6","symbol":"COPPER26JUNFUT","name":"COPPER","instrumenttype":"FUTCOM"}
                ]
                """;

        List<AngelOneScripService.AngelInstrument> instruments =
                AngelOneScripService.parseMaster(master);

        assertEquals(List.of("EQUITY", "ETF", "INDEX", "FUT", "MCX"),
                instruments.stream().map(AngelOneScripService.AngelInstrument::assetType).toList());
        assertEquals("INFY", instruments.get(0).companySymbol());
    }

    @Test
    void ranksGoldEtfsAheadOfBroadNameMatchesAndCommodityContracts() {
        List<AngelOneScripService.AngelInstrument> matches = List.of(
                new AngelOneScripService.AngelInstrument(
                        "MCX", "5", "GOLD26JUNFUT", "GOLD", "MCX", "FUTCOM", null),
                new AngelOneScripService.AngelInstrument(
                        "NSE", "2", "GOLDBEES-EQ", "Nippon India ETF Gold BeES", "ETF", "EQ", null),
                new AngelOneScripService.AngelInstrument(
                        "NSE", "3", "GOLDIETF-EQ", "Gold ETF", "EQUITY", "EQ", null)
        );

        List<AngelOneScripService.AngelInstrument> ordered = matches.stream()
                .sorted(AngelOneScripService.searchOrder("GOLD"))
                .toList();

        assertEquals("GOLD26JUNFUT", ordered.get(0).symbol());
        assertEquals("GOLDBEES-EQ", ordered.get(1).symbol());
        assertEquals("GOLDIETF-EQ", ordered.get(2).symbol());
    }

    @Test
    void mixedSearchResultsKeepEtfsAndCommoditiesVisibleTogether() {
        List<AngelOneScripService.AngelInstrument> matches = List.of(
                new AngelOneScripService.AngelInstrument(
                        "NSE", "1", "GOLDBEES-EQ", "Nippon India ETF Gold BeES", "ETF", "EQ", null),
                new AngelOneScripService.AngelInstrument(
                        "NSE", "2", "GOLDIETF-EQ", "Gold ETF", "ETF", "EQ", null),
                new AngelOneScripService.AngelInstrument(
                        "NSE", "3", "AONEGOLD-EQ", "A One Gold", "EQUITY", "EQ", null),
                new AngelOneScripService.AngelInstrument(
                        "MCX", "4", "GOLD26JUNFUT", "GOLD", "MCX", "FUTCOM", null)
        );

        List<AngelOneScripService.AngelInstrument> results =
                AngelOneScripService.selectSearchResults(matches, "GOLD", 3);

        assertEquals(List.of("MCX", "EQUITY", "ETF"),
                results.stream().map(AngelOneScripService.AngelInstrument::assetType).toList());
    }

    @Test
    void benchmarkAliasesSelectTheExactNseAndBseIndicesFirst() {
        var nifty = instrument("NSE", "99926000", "Nifty 50", "Nifty 50", "INDEX", "AMXIDX");
        var niftyAlpha = instrument("NSE", "99926012", "Nifty Alpha 50",
                "Nifty Alpha 50", "INDEX", "AMXIDX");
        var bankNifty = instrument("NSE", "99926009", "Nifty Bank",
                "Nifty Bank", "INDEX", "AMXIDX");
        var sensex = instrument("BSE", "99919000", "SENSEX", "SENSEX", "INDEX", "AMXIDX");
        var niftyBees = instrument("NSE", "123", "NIFTYBEES-EQ",
                "Nippon India ETF Nifty 50 BeES", "ETF", "EQ");

        assertEquals("NIFTY 50", nifty.displayName());
        assertEquals("NIFTY BANK", bankNifty.displayName());
        assertEquals("SENSEX", sensex.displayName());
        assertEquals(nifty, List.of(niftyAlpha, nifty, niftyBees).stream()
                .sorted(AngelOneScripService.searchOrder("nifty"))
                .findFirst().orElseThrow());
        assertEquals(nifty, List.of(niftyAlpha, nifty).stream()
                .sorted(AngelOneScripService.searchOrder("nifty 50"))
                .findFirst().orElseThrow());
        assertEquals(bankNifty, List.of(niftyAlpha, bankNifty).stream()
                .sorted(AngelOneScripService.searchOrder("bank nifty"))
                .findFirst().orElseThrow());
        assertEquals(sensex, List.of(niftyAlpha, sensex).stream()
                .sorted(AngelOneScripService.searchOrder("sensex"))
                .findFirst().orElseThrow());
        assertEquals(nifty, AngelOneScripService.selectSearchResults(
                List.of(niftyAlpha, nifty), "nifty", 10).get(0));
    }

    @Test
    void prioritizesExactNamesThenListedEquitiesAndShorterSymbols() {
        var exactName = instrument("NSE", "1", "NIFTY ALPHA", "Nif", "INDEX", "AMXIDX");
        var exactEquity = instrument("NSE", "2", "NIFTY-EQ", "Nif Equity", "EQUITY", "EQ");
        var longEquity = instrument("NSE", "3", "NIFTYLONG-EQ", "Nif Long", "EQUITY", "EQ");
        var shortEquity = instrument("NSE", "4", "NF-EQ", "Nif Short", "EQUITY", "EQ");

        List<AngelOneScripService.AngelInstrument> ordered = List.of(
                longEquity, exactEquity, exactName, shortEquity)
                .stream().sorted(AngelOneScripService.searchOrder("nif")).toList();

        assertEquals(exactName, ordered.get(0));
        assertEquals(shortEquity, ordered.get(1));
    }

    @Test
    void ranksPrefixesAboveSubstringsAndEquitiesAboveFutures() {
        var reliance = instrument("NSE", "1", "RELIANCE-EQ",
                "Reliance Industries Limited", "EQUITY", "EQ");
        var reliable = instrument("NSE", "4", "RELIABLE-EQ",
                "Reliable Limited", "EQUITY", "EQ");
        var relianceFuture = instrument("NFO", "2", "RELIANCE27FEBFUT",
                "Reliance", "FUT", "FUTSTK");
        var substringMatch = instrument("NSE", "3", "ABC-EQ",
                "ABC Reliance Holdings", "EQUITY", "EQ");

        List<AngelOneScripService.AngelInstrument> matches = List.of(
                substringMatch, relianceFuture, reliable, reliance);
        List<AngelOneScripService.AngelInstrument> ordered = matches.stream()
                .sorted(AngelOneScripService.searchOrder("reli")).toList();
        List<AngelOneScripService.AngelInstrument> displayed =
                AngelOneScripService.selectSearchResults(ordered, "reli", 10);

        assertEquals(reliance, ordered.get(0));
        assertEquals(reliable, ordered.get(1));
        assertEquals(relianceFuture, ordered.get(2));
        assertEquals(substringMatch, ordered.get(3));
        assertEquals(reliance, displayed.get(0));
    }

    @Test
    void typingFutPromotesFuturesAheadOfEquities() {
        var future = instrument("NFO", "1", "NIFTY27FEBFUT",
                "NIFTY FUTURE", "FUT", "FUTIDX");
        var equity = instrument("NSE", "2", "FUTURE-EQ",
                "Future Limited", "EQUITY", "EQ");

        List<AngelOneScripService.AngelInstrument> ordered = List.of(equity, future).stream()
                .sorted(AngelOneScripService.searchOrder("fut")).toList();

        assertEquals(future, ordered.get(0));
    }

    private static AngelOneScripService.AngelInstrument instrument(
            String exchange, String token, String symbol, String name, String assetType, String instrumentType
    ) {
        return new AngelOneScripService.AngelInstrument(
                exchange, token, symbol, name, assetType, instrumentType, null);
    }
}
