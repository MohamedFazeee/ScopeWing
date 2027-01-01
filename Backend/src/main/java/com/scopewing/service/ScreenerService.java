package com.scopewing.service;

import com.scopewing.dto.SavedScreenDto;
import com.scopewing.dto.ScreenerPresetDto;
import com.scopewing.dto.ScreenerResultDto;
import com.scopewing.dto.ScreenerRunResponse;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.ScreenerRepository;
import com.scopewing.repository.ScreenerRepository.SavedScreenDtoRow;
import com.scopewing.repository.UserRepository;
import com.scopewing.screener.ScreenerQueryParser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ScreenerService {

    private static final List<ScreenerPresetDto> PRESETS = List.of(
            new ScreenerPresetDto("Profit Givers", "Companies with sustained profit and sales growth.",
                    "profit_growth_3y > 15 AND sales_growth_3y > 10 AND roe > 15"),
            new ScreenerPresetDto("Value Stocks", "Lower valuation multiples with manageable debt.",
                    "pe_ratio < 25 AND pb_ratio < 3 AND debt_to_equity < 1"),
            new ScreenerPresetDto("Promoter Rich", "Higher promoter ownership with limited pledging.",
                    "promoter_holding > 50 AND promoter_pledging < 5"),
            new ScreenerPresetDto("Dividend Yielders", "Companies with a meaningful dividend yield and scale.",
                    "dividend_yield > 2 AND market_cap_cr > 1000")
    );

    private final ScreenerRepository screenerRepository;
    private final UserRepository userRepository;
    private final MarketDataService marketDataService;

    public ScreenerService(
            ScreenerRepository screenerRepository,
            UserRepository userRepository,
            MarketDataService marketDataService
    ) {
        this.screenerRepository = screenerRepository;
        this.userRepository = userRepository;
        this.marketDataService = marketDataService;
    }

    public ScreenerRunResponse run(String query) {
        List<ScreenerQueryParser.Condition> conditions = ScreenerQueryParser.parse(query);
        ScreenerRepository.SearchResults matches = screenerRepository.search(conditions);
        List<String> symbols = matches.results().stream().map(ScreenerResultDto::symbol).toList();
        Map<String, BigDecimal> livePrices = symbols.isEmpty()
                ? Map.of() : marketDataService.getLivePrices(symbols);
        List<ScreenerResultDto> results = matches.results().stream()
                .map(item -> withLivePrice(item, livePrices.get(normalizeSymbol(item.symbol()))))
                .toList();
        return new ScreenerRunResponse(results, matches.truncated(), !livePrices.isEmpty());
    }

    public List<ScreenerPresetDto> presets() {
        return PRESETS;
    }

    public List<SavedScreenDto> listSaved(String email) {
        UserAccount user = findUser(email);
        return screenerRepository.findSavedByUserId(user.getId()).stream()
                .map(ScreenerService::toDto)
                .toList();
    }

    @Transactional
    public SavedScreenDto save(String email, String name, String queryText) {
        String normalizedName = name == null ? "" : name.trim();
        if (normalizedName.isEmpty() || normalizedName.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Screen name must contain 1 to 100 characters.");
        }
        String query = queryText == null ? "" : queryText.trim();
        ScreenerQueryParser.parse(query);
        UserAccount user = findUser(email);
        return toDto(screenerRepository.insertSaved(user.getId(), normalizedName, query));
    }

    @Transactional
    public void deleteSaved(String email, long id) {
        if (id < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Saved screen id must be positive.");
        }
        UserAccount user = findUser(email);
        if (!screenerRepository.deleteSaved(id, user.getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Saved screen was not found.");
        }
    }

    private UserAccount findUser(String email) {
        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required.");
        }
        return userRepository.findByEmail(email.trim().toLowerCase(Locale.ROOT))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
    }

    private static SavedScreenDto toDto(SavedScreenDtoRow row) {
        return new SavedScreenDto(row.id(), row.name(), row.queryText(), row.createdAt());
    }

    private static ScreenerResultDto withLivePrice(ScreenerResultDto item, BigDecimal latestPrice) {
        return new ScreenerResultDto(
                item.symbol(), item.companyName(), item.sector(), latestPrice,
                item.marketCapCr(), item.peRatio(), item.pbRatio(), item.roe(), item.roce(),
                item.debtToEquity(), item.dividendYield(), item.promoterHolding(),
                item.promoterPledging(), item.profitGrowth3y(), item.salesGrowth3y());
    }

    private static String normalizeSymbol(String symbol) {
        return symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT)
                .replaceFirst("(?i)\\.(NS|BO)$", "")
                .replaceFirst("(?i)-(EQ|BE|BL|BZ)$", "")
                .replaceAll("[^A-Z0-9]", "");
    }
}
