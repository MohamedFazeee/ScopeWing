package com.scopewing.service;

import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.model.FundamentalsRecord;
import com.scopewing.repository.FundamentalsRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class CompanyFundamentalsService {

    private static final Logger log = LoggerFactory.getLogger(CompanyFundamentalsService.class);
    private static final Pattern VALID_SYMBOL = Pattern.compile("[A-Z0-9][A-Z0-9._-]{0,31}");
    private static final Pattern EXCHANGE_SUFFIX = Pattern.compile("(?i)(-EQ|-BE|-BL|-BZ)$");

    private final FundamentalsRepository fundamentalsRepository;

    public CompanyFundamentalsService(FundamentalsRepository fundamentalsRepository) {
        this.fundamentalsRepository = fundamentalsRepository;
    }

    public CompanyFundamentalsDto getFundamentals(String rawSymbol) {
        String symbol = rawSymbol == null ? "" : rawSymbol.trim().toUpperCase(Locale.ROOT);
        if (!VALID_SYMBOL.matcher(symbol).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid ticker symbol.");
        }
        symbol = EXCHANGE_SUFFIX.matcher(symbol).replaceFirst("");
        try {
            return fundamentalsRepository.findLatestBySymbol(symbol)
                    .filter(record -> !record.synthetic())
                    .map(CompanyFundamentalsService::toDto)
                    .orElseGet(CompanyFundamentalsService::unavailable);
        } catch (DataAccessException ex) {
            log.warn("Fundamentals lookup failed for {}: {}", symbol, ex.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Company fundamentals are temporarily unavailable.");
        }
    }

    private static CompanyFundamentalsDto toDto(FundamentalsRecord record) {
        return new CompanyFundamentalsDto(
                record.marketCapCr(), record.peRatio(), record.pbRatio(), record.roePct(),
                record.debtToEquity(), record.sourceName(), record.sourceUrl(), record.periodLabel(),
                record.fetchedAt(), true
        );
    }

    private static CompanyFundamentalsDto unavailable() {
        return new CompanyFundamentalsDto(null, null, null, null, null,
                "Not available", null, null, null, false);
    }
}
