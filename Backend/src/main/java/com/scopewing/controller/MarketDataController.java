package com.scopewing.controller;

import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.service.MarketDataService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/market")
public class MarketDataController {

    private final MarketDataService marketDataService;

    public MarketDataController(MarketDataService marketDataService) {
        this.marketDataService = marketDataService;
    }

    @GetMapping("/{symbol}")
    public MarketQuoteResponse getQuote(@PathVariable String symbol) {
        return marketDataService.getQuote(symbol);
    }
}
