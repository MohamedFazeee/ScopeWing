package com.scopewing.service;

import com.scopewing.dto.WatchlistItemDto;
import com.scopewing.model.CompanyRecord;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.CompanyRepository;
import com.scopewing.repository.UserRepository;
import com.scopewing.repository.WatchlistRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WatchlistServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private CompanyRepository companyRepository;
    @Mock private WatchlistRepository watchlistRepository;

    @Test
    void unknownCompaniesCannotBeAdded() {
        WatchlistService service = new WatchlistService(userRepository, companyRepository, watchlistRepository);
        when(userRepository.findByEmail("person@example.com"))
                .thenReturn(Optional.of(mock(UserAccount.class)));
        when(companyRepository.findBySymbol("UNKNOWN")).thenReturn(Optional.empty());

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.add("person@example.com", "unknown"));

        assertEquals(404, error.getStatusCode().value());
        verifyNoInteractions(watchlistRepository);
    }

    @Test
    void yahooListingMatchesCanBeSavedForTheSignedInUser() {
        WatchlistService service = new WatchlistService(userRepository, companyRepository, watchlistRepository);
        UserAccount user = mock(UserAccount.class);
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(user.getId()).thenReturn(17L);
        when(user.getEmail()).thenReturn("person@example.com");
        when(companyRepository.findBySymbol("INFY")).thenReturn(Optional.of(new CompanyRecord(
                "INFY", null, "Infosys Limited", "NSE", "YAHOO_LISTING_MATCH",
                false, "Yahoo Finance Symbol Search", null, null
        )));
        List<WatchlistItemDto> saved = List.of(
                new WatchlistItemDto("INFY", "Infosys Limited", "NSE", null)
        );
        when(watchlistRepository.findByOwnerEmail("person@example.com")).thenReturn(saved);

        List<WatchlistItemDto> result = service.add("person@example.com", "infy");

        verify(watchlistRepository).add(17L, "INFY");
        assertEquals(saved, result);
    }

    @Test
    void syntheticAndUnlistedCompaniesCannotBeAdded() {
        WatchlistService service = new WatchlistService(userRepository, companyRepository, watchlistRepository);
        when(userRepository.findByEmail("person@example.com"))
                .thenReturn(Optional.of(mock(UserAccount.class)));
        when(companyRepository.findBySymbol("SYNTHPRIV")).thenReturn(Optional.of(new CompanyRecord(
                "SYNTHPRIV", null, "Synthetic Private Company", "NSE", "UNLISTED",
                true, "Synthetic seed", null, null
        )));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.add("person@example.com", "SYNTHPRIV"));

        assertEquals(404, error.getStatusCode().value());
        verifyNoInteractions(watchlistRepository);
    }
}
