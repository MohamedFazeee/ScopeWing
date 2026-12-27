package com.scopewing.service;

import com.scopewing.dto.WatchlistItemDto;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.UserRepository;
import com.scopewing.repository.WatchlistRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;

@Service
public class WatchlistService {

    private final UserRepository userRepository;
    private final CompanyRepository companyRepository;
    private final WatchlistRepository watchlistRepository;

    public WatchlistService(UserRepository userRepository, CompanyRepository companyRepository,
                            WatchlistRepository watchlistRepository) {
        this.userRepository = userRepository;
        this.companyRepository = companyRepository;
        this.watchlistRepository = watchlistRepository;
    }

    public List<WatchlistItemDto> list(String email) {
        return watchlistRepository.findByOwnerEmail(normalizeEmail(email));
    }

    @Transactional
    public List<WatchlistItemDto> add(String email, String rawSymbol) {
        String symbol = normalizeSymbol(rawSymbol);
        UserAccount user = findUser(email);
        CompanyRecord company = companyRepository.findBySymbol(symbol).orElse(null);
        if (!isEligibleListing(company)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "Only listed, non-synthetic NSE/BSE company matches can be added to the watchlist.");
        }
        watchlistRepository.add(user.getId(), symbol);
        return watchlistRepository.findByOwnerEmail(user.getEmail());
    }

    @Transactional
    public List<WatchlistItemDto> remove(String email, String rawSymbol) {
        UserAccount user = findUser(email);
        watchlistRepository.remove(user.getId(), normalizeSymbol(rawSymbol));
        return watchlistRepository.findByOwnerEmail(user.getEmail());
    }

    private UserAccount findUser(String email) {
        return userRepository.findByEmail(normalizeEmail(email))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
    }

    private static String normalizeEmail(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeSymbol(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean isEligibleListing(CompanyRecord company) {
        if (company == null || company.synthetic()
                || !("NSE".equalsIgnoreCase(company.exchange()) || "BSE".equalsIgnoreCase(company.exchange()))) {
            return false;
        }
        return "LISTED".equalsIgnoreCase(company.status())
                || (company.status() != null
                && company.status().toUpperCase(Locale.ROOT).endsWith("_LISTING_MATCH"));
    }
}
