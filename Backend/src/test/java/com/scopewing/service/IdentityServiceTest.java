package com.scopewing.service;

import com.scopewing.config.AppProperties;
import com.scopewing.dto.FundamentalsResult;
import com.scopewing.dto.IdentityResult;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.VerificationStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdentityServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00Z");

    private final List<CompanyRecord> catalog = List.of(
            new CompanyRecord("SYNTHALPHA", "L99999XX2020SYN000001", "SynthAlpha Demo Industries Limited", "NSE", "LISTED", true, "SYNTHETIC_TEST_DATA", null, NOW),
            new CompanyRecord("SYNTHBETA", "L99999XX2021SYN000002", "SynthBeta Demo Motors Limited", "BSE", "LISTED", true, "SYNTHETIC_TEST_DATA", null, NOW),
            new CompanyRecord("SYNTHPRIV", "U99999XX2023SYN000005", "SynthPriv Demo Ventures Private Limited", "UNLISTED", "UNLISTED", true, "SYNTHETIC_TEST_DATA", null, NOW)
    );

    private final IdentityService service = new IdentityService(null, new AppProperties(
            false, 10, 10240, 15, null, null, null,
            new AppProperties.Identity(0.85), null
    ));

    @Test
    void exactSymbolMatchReturnsVerifiedListed() {
        IdentityResult result = service.verifyAgainstCatalog("synthalpha", null, catalog, 0.85, NOW);
        assertEquals(VerificationStatus.VERIFIED_LISTED, result.status());
        assertEquals("SYNTHALPHA", result.matchedSymbol());
        assertEquals(1.0, result.similarityScore());
        assertFalse(result.dataUnavailable());
    }

    @Test
    void exactCinMatchReturnsVerifiedListed() {
        IdentityResult result = service.verifyAgainstCatalog("SynthAlpha Lookup", "L99999XX2020SYN000001", catalog, 0.85, NOW);
        assertEquals(VerificationStatus.VERIFIED_LISTED, result.status());
        assertEquals("SYNTHALPHA", result.matchedSymbol());
    }

    @Test
    void exactNormalizedNameIgnoresSuffix() {
        IdentityResult result = service.verifyAgainstCatalog("SynthAlpha Demo Industries", null, catalog, 0.85, NOW);
        assertEquals(VerificationStatus.VERIFIED_LISTED, result.status());
        assertEquals("SYNTHALPHA", result.matchedSymbol());
    }

    @Test
    void unlistedCompanyReturnsUnlistedStatus() {
        IdentityResult result = service.verifyAgainstCatalog("SYNTHPRIV", null, catalog, 0.85, NOW);
        assertEquals(VerificationStatus.UNLISTED, result.status());
        assertEquals("SYNTHPRIV", result.matchedSymbol());
    }

    @Test
    void yahooListingMatchIsNotPromotedToExchangeVerification() {
        CompanyRecord yahooMatch = new CompanyRecord(
                "INFY", null, "Infosys Limited", "NSE", "YAHOO_LISTING_MATCH",
                false, "Yahoo Finance Symbol Search", null, NOW
        );

        IdentityResult result = service.verifyAgainstCatalog(
                "INFY", null, List.of(yahooMatch), 0.85, NOW
        );

        assertEquals(VerificationStatus.YAHOO_LISTING_MATCH, result.status());
        assertEquals("Yahoo Finance Symbol Search", result.sourceName());
        assertFalse(result.synthetic());
    }

    @Test
    void exchangeSuffixMatchesOnlyTheCorrespondingListing() {
        CompanyRecord yahooMatch = new CompanyRecord(
                "IRCTC", null, "Indian Railway Catering & Tourism Corporation Limited",
                "NSE", "YAHOO_LISTING_MATCH", false, "Yahoo Finance Symbol Search", null, NOW
        );

        IdentityResult nse = service.verifyAgainstCatalog("IRCTC.NS", null, List.of(yahooMatch), 0.85, NOW);
        IdentityResult bse = service.verifyAgainstCatalog("IRCTC.BO", null, List.of(yahooMatch), 0.85, NOW);

        assertEquals(VerificationStatus.YAHOO_LISTING_MATCH, nse.status());
        assertEquals(VerificationStatus.NOT_FOUND, bse.status());
    }

    @Test
    void exchangeTradingSuffixesMatchExactSymbolsInsteadOfLookalikes() {
        CompanyRecord tataCapital = new CompanyRecord(
                "TATACAP", null, "Tata Capital Limited", "NSE", "LISTED",
                false, "TEST_DATA", null, NOW
        );
        CompanyRecord eternal = new CompanyRecord(
                "ETERNAL", null, "Eternal Limited", "NSE", "LISTED",
                false, "TEST_DATA", null, NOW
        );

        IdentityResult tata = service.verifyAgainstCatalog(
                "  tatacap-eq ", null, List.of(tataCapital), 0.85, NOW
        );
        IdentityResult renamedTicker = service.verifyAgainstCatalog(
                "ETERNAL-EQ", null, List.of(eternal), 0.85, NOW
        );

        assertEquals(VerificationStatus.VERIFIED_LISTED, tata.status());
        assertEquals("TATACAP", tata.matchedSymbol());
        assertNotNull(new SuitabilityScoringService().score(
                tata, FundamentalsResult.unavailable("Missing"), null, null, null, null, NOW
        ).totalScore());
        assertEquals(VerificationStatus.VERIFIED_LISTED, renamedTicker.status());
        assertEquals("ETERNAL", renamedTicker.matchedSymbol());
    }

    @Test
    void lookalikeNameTriggersLookalikeAlert() {
        IdentityResult result = service.verifyAgainstCatalog("SynthAlpa Demo Industries", null, catalog, 0.85, NOW);
        assertEquals(VerificationStatus.LOOKALIKE_ALERT, result.status());
        assertEquals("SYNTHALPHA", result.matchedSymbol());
        assertTrue(result.similarityScore() >= 0.85);
        assertEquals(
                "Did you mean SynthAlpha Demo Industries Limited? We couldn't calculate a score because the symbol didn't match exactly. Please select SynthAlpha Demo Industries Limited from the search list.",
                result.lookalikeWarning()
        );
    }

    @Test
    void unknownCompanyReturnsNotFound() {
        IdentityResult result = service.verifyAgainstCatalog("QuantumZebra Textiles", null, catalog, 0.85, NOW);
        assertEquals(VerificationStatus.NOT_FOUND, result.status());
        assertFalse(result.dataUnavailable());
    }

    @Test
    void emptyCatalogIsNeverReportedAsUnlisted() {
        IdentityResult result = service.verifyAgainstCatalog("SYNTHALPHA", null, List.of(), 0.85, NOW);
        assertEquals(VerificationStatus.NOT_FOUND, result.status());
        assertTrue(result.dataUnavailable());
    }
}
