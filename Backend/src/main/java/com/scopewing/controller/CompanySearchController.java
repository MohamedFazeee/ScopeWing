package com.scopewing.controller;

import com.scopewing.dto.CompanySearchResultDto;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.service.MarketDataService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/companies")
public class CompanySearchController {

    private final MarketDataService marketDataService;

    public CompanySearchController(MarketDataService marketDataService) {
        this.marketDataService = marketDataService;
    }

    @GetMapping("/search")
    public List<CompanySearchResultDto> search(@RequestParam("q") String query) {
        return marketDataService.searchCompanies(query);
    }

    @GetMapping("/{symbol}")
    public MarketQuoteResponse getQuote(@PathVariable String symbol) {
        return marketDataService.getQuote(symbol);
    }
}
