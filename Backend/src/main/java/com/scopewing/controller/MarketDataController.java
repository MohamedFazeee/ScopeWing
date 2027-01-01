package com.scopewing.controller;

import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.MarketChartResponse;
import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.service.CompanyFundamentalsService;
import com.scopewing.service.MarketDataService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/market")
public class MarketDataController {

    private final MarketDataService marketDataService;
    private final CompanyFundamentalsService fundamentalsService;

    public MarketDataController(MarketDataService marketDataService, CompanyFundamentalsService fundamentalsService) {
        this.marketDataService = marketDataService;
        this.fundamentalsService = fundamentalsService;
    }

    @GetMapping("/{symbol}")
    public MarketQuoteResponse getQuote(@PathVariable String symbol) {
        return marketDataService.getQuote(symbol);
    }

    @GetMapping("/{symbol}/candles")
    public MarketChartResponse getCandles(
            @PathVariable String symbol,
            @RequestParam(defaultValue = "1D") String timeframe,
            @RequestParam(defaultValue = "false") boolean latestOnly
    ) {
        return marketDataService.getChart(symbol, timeframe, latestOnly);
    }

    @GetMapping("/{symbol}/fundamentals")
    public CompanyFundamentalsDto getFundamentals(@PathVariable String symbol) {
        return fundamentalsService.getFundamentals(symbol);
    }
}
