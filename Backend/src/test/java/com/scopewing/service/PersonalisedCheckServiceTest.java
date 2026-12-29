package com.scopewing.service;

import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PersonalisedCheckServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private MarketDataService marketDataService;
    @Mock private CompanyFundamentalsService fundamentalsService;

    @Test
    void comparesLiveQuoteAndAvailableFundamentalsToSavedPreferences() {
        UserAccount user = new UserAccount("Investor", "person@example.com", "hash");
        user.updateInvestmentPreferences(
                new BigDecimal("110"), new BigDecimal("10000"), new BigDecimal("25"), 150000L);
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(marketDataService.getQuote("ABC")).thenReturn(quote());
        when(fundamentalsService.getFundamentals("ABC-EQ")).thenReturn(new CompanyFundamentalsDto(
                new BigDecimal("8000"), new BigDecimal("20"), null, null, null,
                "Imported fundamentals", null, "FY2025", null, true));

        var result = new PersonalisedCheckService(userRepository, marketDataService, fundamentalsService)
                .check("person@example.com", "ABC");

        assertEquals(50, result.overallScore());
        assertEquals("Moderate Match", result.matchLabel());
        assertEquals("MATCH", result.factors().get(0).status());
        assertEquals("MISMATCH", result.factors().get(1).status());
        assertTrue(result.factors().get(1).reason().contains("below your minimum"));
        assertEquals("MISMATCH", result.factors().get(2).status());
        assertEquals("MATCH", result.factors().get(3).status());
        assertEquals("ABC-EQ", result.symbol());
    }

    @Test
    void reportsUnsetPreferencesAsPartialAndExplainsMissingMetrics() {
        UserAccount user = new UserAccount("Investor", "person@example.com", "hash");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(marketDataService.getQuote("ABC")).thenReturn(quote());
        when(fundamentalsService.getFundamentals("ABC-EQ")).thenReturn(new CompanyFundamentalsDto(
                null, null, null, null, null, "Not available", null, null, null, false));

        var result = new PersonalisedCheckService(userRepository, marketDataService, fundamentalsService)
                .check("person@example.com", "ABC");

        assertEquals(50, result.overallScore());
        assertTrue(result.factors().stream().allMatch(factor -> "PARTIAL".equals(factor.status())));
        assertTrue(result.factors().get(2).reason().contains("Angel One's live quote does not provide"));
        assertTrue(result.factors().get(0).userPreference().contains("No maximum"));
    }

    private static MarketQuoteResponse quote() {
        return new MarketQuoteResponse(
                "ABC-EQ", "ABC Limited", "NSE", new BigDecimal("100"), new BigDecimal("99"),
                new BigDecimal("1.01"), 100000, LocalDate.now(), "Live Market Data", "LIVE_ANGEL_ONE",
                null, "MISS", false, java.util.List.of(), null, "EQUITY",
                new BigDecimal("99"), new BigDecimal("101"), new BigDecimal("98"));
    }
}
