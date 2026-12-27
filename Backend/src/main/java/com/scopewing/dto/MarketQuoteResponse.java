package com.scopewing.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record MarketQuoteResponse(
        String symbol,
        String companyName,
        String exchange,
        BigDecimal latestPrice,
        BigDecimal previousClose,
        BigDecimal changePct,
        long latestVolume,
        LocalDate latestTradeDate,
        String source,
        String dataSource,
        String sourceUrl,
        String cacheStatus,
        boolean synthetic,
        List<PricePointDto> priceSeries,
        CompanyFundamentalsDto fundamentals,
        String assetType,
        BigDecimal open,
        BigDecimal dayHigh,
        BigDecimal dayLow
) {
    public MarketQuoteResponse(
            String symbol,
            String companyName,
            String exchange,
            BigDecimal latestPrice,
            BigDecimal previousClose,
            BigDecimal changePct,
            long latestVolume,
            LocalDate latestTradeDate,
            String source,
            String dataSource,
            String sourceUrl,
            String cacheStatus,
            boolean synthetic,
            List<PricePointDto> priceSeries,
            CompanyFundamentalsDto fundamentals,
            String assetType
    ) {
        this(symbol, companyName, exchange, latestPrice, previousClose, changePct, latestVolume, latestTradeDate,
                source, dataSource, sourceUrl, cacheStatus, synthetic, priceSeries, fundamentals, assetType,
                null, null, null);
    }

    public MarketQuoteResponse(
            String symbol,
            String companyName,
            String exchange,
            BigDecimal latestPrice,
            BigDecimal previousClose,
            BigDecimal changePct,
            long latestVolume,
            LocalDate latestTradeDate,
            String source,
            String dataSource,
            String sourceUrl,
            String cacheStatus,
            boolean synthetic,
            List<PricePointDto> priceSeries,
            CompanyFundamentalsDto fundamentals
    ) {
        this(symbol, companyName, exchange, latestPrice, previousClose, changePct, latestVolume, latestTradeDate,
                source, dataSource, sourceUrl, cacheStatus, synthetic, priceSeries, fundamentals, "EQUITY",
                null, null, null);
    }
}
