package com.scopewing.service;

import com.scopewing.config.AppProperties;
import com.scopewing.dto.IdentityResult;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.VerificationStatus;
import com.scopewing.repository.CompanyRepository;
import org.apache.commons.text.similarity.JaroWinklerSimilarity;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Verifies company identity using exact match on symbol/CIN/normalized name,
 * falling back to Jaro-Winkler similarity for lookalike detection.
 */
@Service
public class IdentityService {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9\\s]");
    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern SYMBOL_SUFFIX = Pattern.compile("(?i)(\\.NS|\\.BO|-EQ|-BE|-BL|-BZ)$");
    private static final Pattern CORP_SUFFIXES = Pattern.compile(
            "\\b(limited|ltd|private|pvt|incorporated|inc|corporation|corp|india|co|company)\\b"
    );

    private final CompanyRepository companyRepository;
    private final double lookalikeThreshold;
    private final JaroWinklerSimilarity jaroWinkler = new JaroWinklerSimilarity();

    public IdentityService(CompanyRepository companyRepository, AppProperties properties) {
        this.companyRepository = companyRepository;
        this.lookalikeThreshold = properties.identity() != null ? properties.identity().lookalikeThreshold() : 0.85;
    }

    public IdentityResult verify(String rawQuery, String rawCin) {
        Instant now = Instant.now();
        List<CompanyRecord> companies;
        try {
            companies = companyRepository.findAll().stream()
                    .filter(company -> !company.synthetic())
                    .toList();
        } catch (Exception ex) {
            return new IdentityResult(
                    VerificationStatus.NOT_FOUND,
                    VerificationStatus.NOT_FOUND.getLabel(),
                    rawQuery,
                    null, null, null, null,
                    null,
                    "Company master data source is currently unavailable. Status cannot be verified as Unlisted.",
                    true, false, "Company Master DB (Unavailable)", null, now
            );
        }

        return verifyAgainstCatalog(rawQuery, rawCin, companies, lookalikeThreshold, now);
    }

    /**
     * Pure deterministic verification method suitable for direct unit testing.
     */
    public IdentityResult verifyAgainstCatalog(
            String rawQuery,
            String rawCin,
            List<CompanyRecord> companies,
            double threshold,
            Instant checkedAt
    ) {
        if (companies == null || companies.isEmpty()) {
            return new IdentityResult(
                    VerificationStatus.NOT_FOUND,
                    VerificationStatus.NOT_FOUND.getLabel(),
                    rawQuery,
                    null, null, null, null,
                    null,
                    "Company master dataset is empty. Missing data is never reported as Unlisted.",
                    true, false, "Company Master DB (Empty)", null, checkedAt
            );
        }

        String trimmedQuery = rawQuery == null ? "" : rawQuery.trim();
        String trimmedCin = rawCin == null ? "" : rawCin.trim();
        String normalizedQuery = normalizeName(trimmedQuery);
        String upperQuery = trimmedQuery.toUpperCase(Locale.ROOT);
        String baseSymbolQuery = normalizeSymbol(trimmedQuery);
        String requestedExchange = upperQuery.endsWith(".NS") ? "NSE"
                : upperQuery.endsWith(".BO") ? "BSE" : null;

        // 1. Exact CIN match (if provided or typed in query)
        if (!trimmedCin.isEmpty()) {
            for (CompanyRecord c : companies) {
                if (c.cin() != null && c.cin().equalsIgnoreCase(trimmedCin)) {
                    return exactMatch(trimmedQuery, c, checkedAt);
                }
            }
        }
        for (CompanyRecord c : companies) {
            if (c.cin() != null && c.cin().equalsIgnoreCase(trimmedQuery)) {
                return exactMatch(trimmedQuery, c, checkedAt);
            }
        }

        // 2. Exact symbol match
        boolean symbolFoundOnOtherExchange = false;
        for (CompanyRecord c : companies) {
            if (normalizeSymbol(c.symbol()).equals(baseSymbolQuery)) {
                if (requestedExchange == null || requestedExchange.equalsIgnoreCase(c.exchange())) {
                    return exactMatch(trimmedQuery, c, checkedAt);
                }
                symbolFoundOnOtherExchange = true;
            }
        }
        if (symbolFoundOnOtherExchange) {
            return new IdentityResult(
                    VerificationStatus.NOT_FOUND,
                    VerificationStatus.NOT_FOUND.getLabel(),
                    trimmedQuery,
                    null, null, null, null,
                    null,
                    "The stored ticker uses a different exchange suffix; resolve the requested NSE/BSE listing before assessing identity.",
                    false,
                    false,
                    "Company Master DB",
                    null,
                    checkedAt
            );
        }

        // 3. Exact normalized company name match
        for (CompanyRecord c : companies) {
            if (!normalizedQuery.isEmpty() && normalizeName(c.name()).equals(normalizedQuery)) {
                return exactMatch(trimmedQuery, c, checkedAt);
            }
        }

        // 4. Jaro-Winkler lookalike detection
        CompanyRecord bestCandidate = null;
        double bestScore = 0.0;
        for (CompanyRecord c : companies) {
            String candidateName = normalizeName(c.name());
            String candidateSymbol = normalizeSymbol(c.symbol()).toLowerCase(Locale.ROOT);
            double nameScore = (!normalizedQuery.isEmpty() && !candidateName.isEmpty())
                    ? jaroWinkler.apply(normalizedQuery, candidateName) : 0.0;
            String normalizedSymbolQuery = normalizeSymbol(trimmedQuery).toLowerCase(Locale.ROOT);
            double symbolScore = normalizedSymbolQuery.isEmpty()
                    ? 0.0 : jaroWinkler.apply(normalizedSymbolQuery, candidateSymbol);
            double score = Math.max(nameScore, symbolScore);
            if (score > bestScore) {
                bestScore = score;
                bestCandidate = c;
            }
        }

        if (bestCandidate != null && bestScore >= threshold) {
            double rounded = Math.round(bestScore * 1000.0) / 1000.0;
            String warning = String.format(
                    Locale.ROOT,
                    "Did you mean %s? We couldn't calculate a score because the symbol didn't match exactly. Please select %s from the search list.",
                    bestCandidate.name(), bestCandidate.name()
            );
            return new IdentityResult(
                    VerificationStatus.LOOKALIKE_ALERT,
                    VerificationStatus.LOOKALIKE_ALERT.getLabel(),
                    trimmedQuery,
                    bestCandidate.symbol(),
                    bestCandidate.name(),
                    bestCandidate.cin(),
                    bestCandidate.exchange(),
                    rounded,
                    warning,
                    false,
                    bestCandidate.synthetic(),
                    bestCandidate.sourceName(),
                    bestCandidate.sourceUrl(),
                    checkedAt
            );
        }

        return new IdentityResult(
                VerificationStatus.NOT_FOUND,
                VerificationStatus.NOT_FOUND.getLabel(),
                trimmedQuery,
                null, null, null, null,
                bestScore > 0 ? Math.round(bestScore * 1000.0) / 1000.0 : null,
                "No matching or lookalike company was found in the loaded company master.",
                false,
                false,
                "Company Master DB",
                null,
                checkedAt
        );
    }

    private IdentityResult exactMatch(String query, CompanyRecord company, Instant checkedAt) {
        VerificationStatus status;
        if ("UNLISTED".equalsIgnoreCase(company.status())) {
            status = VerificationStatus.UNLISTED;
        } else if (company.status() != null
                && company.status().toUpperCase(Locale.ROOT).endsWith("_LISTING_MATCH")) {
            status = VerificationStatus.EXCHANGE_LISTING_MATCH;
        } else {
            status = VerificationStatus.VERIFIED_LISTED;
        }
        return new IdentityResult(
                status,
                status.getLabel(),
                query,
                company.symbol(),
                company.name(),
                company.cin(),
                company.exchange(),
                1.0,
                null,
                false,
                company.synthetic(),
                company.sourceName(),
                company.sourceUrl(),
                checkedAt
        );
    }

    public static String normalizeName(String input) {
        if (input == null) {
            return "";
        }
        String lower = input.toLowerCase(Locale.ROOT);
        String alnum = NON_ALNUM.matcher(lower).replaceAll(" ");
        String stripped = CORP_SUFFIXES.matcher(alnum).replaceAll(" ");
        return MULTI_SPACE.matcher(stripped).replaceAll(" ").trim();
    }

    private static String normalizeSymbol(String input) {
        if (input == null) {
            return "";
        }
        return SYMBOL_SUFFIX.matcher(input.trim().toUpperCase(Locale.ROOT)).replaceFirst("");
    }
}
