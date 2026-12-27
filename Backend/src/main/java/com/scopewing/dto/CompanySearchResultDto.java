package com.scopewing.dto;

public record CompanySearchResultDto(
        String symbol,
        String companyName,
        String exchange,
        String assetType
) {
    public CompanySearchResultDto(String symbol, String companyName, String exchange) {
        this(symbol, companyName, exchange, "EQUITY");
    }
}
