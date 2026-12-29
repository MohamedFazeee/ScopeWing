package com.scopewing.service;

import com.scopewing.dto.CompanyFundamentalsDto;
import com.scopewing.dto.MarketQuoteResponse;
import com.scopewing.dto.PersonalisedCheckResponse;
import com.scopewing.dto.PersonalisedCheckResponse.Factor;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class PersonalisedCheckService {

    private final UserRepository userRepository;
    private final MarketDataService marketDataService;
    private final CompanyFundamentalsService fundamentalsService;

    public PersonalisedCheckService(
            UserRepository userRepository,
            MarketDataService marketDataService,
            CompanyFundamentalsService fundamentalsService
    ) {
        this.userRepository = userRepository;
        this.marketDataService = marketDataService;
        this.fundamentalsService = fundamentalsService;
    }

    public PersonalisedCheckResponse check(String email, String symbol) {
        UserAccount user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
        MarketQuoteResponse quote = marketDataService.getQuote(symbol);
        CompanyFundamentalsDto fundamentals = fundamentalsService.getFundamentals(quote.symbol());

        List<Factor> factors = new ArrayList<>();
        factors.add(compareMaximum(
                "Share price",
                user.getPreferredMaxPrice(),
                quote.latestPrice(),
                formatCurrency(user.getPreferredMaxPrice()),
                formatCurrency(quote.latestPrice()),
                "share price",
                "The live share price is within your maximum price preference.",
                "The live share price is above your maximum price preference.",
                "Angel One has not returned a live share price for comparison."
        ));
        factors.add(compareMinimum(
                "Trading volume",
                user.getPreferredMinDailyVolume(),
                quote.latestVolume(),
                formatInteger(user.getPreferredMinDailyVolume()),
                formatInteger(quote.latestVolume()),
                "daily volume",
                "Today's live trading volume meets your minimum.",
                "Today's live trading volume is below your minimum.",
                "Angel One has not returned a live volume value for comparison."
        ));
        factors.add(compareMinimum(
                "Market capitalization",
                user.getPreferredMinMarketCapCr(),
                fundamentals.marketCapCr(),
                formatCrore(user.getPreferredMinMarketCapCr()),
                formatCrore(fundamentals.marketCapCr()),
                "market capitalization",
                "The latest available market capitalization meets your minimum.",
                "The latest available market capitalization is below your minimum.",
                "No non-synthetic imported market-cap value is available. Angel One's live quote does not provide market capitalization."
        ));
        factors.add(compareMaximum(
                "P/E ratio",
                user.getPreferredMaxPeRatio(),
                fundamentals.peRatio(),
                formatNumber(user.getPreferredMaxPeRatio()),
                formatNumber(fundamentals.peRatio()),
                "P/E ratio",
                "The latest available P/E ratio is within your maximum.",
                "The latest available P/E ratio is above your maximum.",
                "No non-synthetic imported P/E value is available. Angel One's live quote does not provide a P/E ratio."
        ));

        int score = (int) Math.round(factors.stream().mapToInt(PersonalisedCheckService::factorPoints).sum() / 4.0);
        String label = score >= 75 ? "Strong Match" : score >= 50 ? "Moderate Match" : "Low Match";
        return new PersonalisedCheckResponse(
                quote.symbol(),
                quote.companyName(),
                quote.latestPrice(),
                quote.latestVolume(),
                fundamentals.marketCapCr(),
                fundamentals.peRatio(),
                fundamentals.sourceName(),
                score,
                label,
                List.copyOf(factors)
        );
    }

    private static Factor compareMaximum(
            String name,
            BigDecimal preference,
            BigDecimal value,
            String formattedPreference,
            String formattedValue,
            String preferenceLabel,
            String matchReason,
            String mismatchReason,
            String missingValueReason
    ) {
        if (preference == null && value == null) {
            return partial(name, "No maximum " + preferenceLabel + " set in your profile.",
                    "Not available", "Set a maximum preference in your profile. " + missingValueReason);
        }
        if (preference == null) {
            return partial(name, "No maximum " + preferenceLabel + " set in your profile.",
                    formattedValue, "Set a " + preferenceLabel + " in your profile to assess this factor.");
        }
        if (value == null) {
            return partial(name, "Maximum " + preferenceLabel + ": " + formattedPreference,
                    "Not available", missingValueReason);
        }
        if (value.signum() <= 0) {
            return mismatch(name, "Maximum " + preferenceLabel + ": " + formattedPreference,
                    formattedValue, "The reported value is not positive, so it does not meet your preference.");
        }
        if (value.compareTo(preference) <= 0) {
            return match(name, "Maximum " + preferenceLabel + ": " + formattedPreference, formattedValue, matchReason);
        }
        return mismatch(name, "Maximum " + preferenceLabel + ": " + formattedPreference, formattedValue, mismatchReason);
    }

    private static Factor compareMinimum(
            String name,
            BigDecimal preference,
            BigDecimal value,
            String formattedPreference,
            String formattedValue,
            String preferenceLabel,
            String matchReason,
            String mismatchReason,
            String missingValueReason
    ) {
        if (preference == null && value == null) {
            return partial(name, "No minimum " + preferenceLabel + " set in your profile.",
                    "Not available", "Set a minimum preference in your profile. " + missingValueReason);
        }
        if (preference == null) {
            return partial(name, "No minimum " + preferenceLabel + " set in your profile.",
                    formattedValue, "Set a " + preferenceLabel + " in your profile to assess this factor.");
        }
        if (value == null) {
            return partial(name, "Minimum " + preferenceLabel + ": " + formattedPreference,
                    "Not available", missingValueReason);
        }
        if (value.compareTo(preference) >= 0) {
            return match(name, "Minimum " + preferenceLabel + ": " + formattedPreference, formattedValue, matchReason);
        }
        return mismatch(name, "Minimum " + preferenceLabel + ": " + formattedPreference, formattedValue, mismatchReason);
    }

    private static Factor compareMinimum(
            String name,
            Long preference,
            long value,
            String formattedPreference,
            String formattedValue,
            String preferenceLabel,
            String matchReason,
            String mismatchReason,
            String missingValueReason
    ) {
        if (preference == null && value <= 0) {
            return partial(name, "No minimum " + preferenceLabel + " set in your profile.",
                    "Not available", "Set a minimum preference in your profile. " + missingValueReason);
        }
        if (preference == null) {
            return partial(name, "No minimum " + preferenceLabel + " set in your profile.",
                    formattedValue, "Set a " + preferenceLabel + " in your profile to assess this factor.");
        }
        if (value <= 0) {
            return partial(name, "Minimum " + preferenceLabel + ": " + formattedPreference,
                    "Not available", missingValueReason);
        }
        if (value >= preference) {
            return match(name, "Minimum " + preferenceLabel + ": " + formattedPreference, formattedValue, matchReason);
        }
        return mismatch(name, "Minimum " + preferenceLabel + ": " + formattedPreference, formattedValue, mismatchReason);
    }

    private static Factor match(String name, String preference, String value, String reason) {
        return new Factor(name, "MATCH", preference, value, reason);
    }

    private static Factor mismatch(String name, String preference, String value, String reason) {
        return new Factor(name, "MISMATCH", preference, value, reason);
    }

    private static Factor partial(String name, String preference, String value, String reason) {
        return new Factor(name, "PARTIAL", preference, value, reason);
    }

    private static int factorPoints(Factor factor) {
        return switch (factor.status()) {
            case "MATCH" -> 100;
            case "PARTIAL" -> 50;
            default -> 0;
        };
    }

    private static String formatCurrency(BigDecimal value) {
        return value == null ? "Not available" : "₹" + value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String formatCrore(BigDecimal value) {
        return value == null ? "Not available" : value.stripTrailingZeros().toPlainString() + " Cr";
    }

    private static String formatNumber(BigDecimal value) {
        return value == null ? "Not available" : value.stripTrailingZeros().toPlainString();
    }

    private static String formatInteger(Long value) {
        return value == null ? "Not available" : NumberFormat.getIntegerInstance(Locale.ROOT).format(value);
    }

    private static String formatInteger(long value) {
        return NumberFormat.getIntegerInstance(Locale.ROOT).format(value);
    }
}
