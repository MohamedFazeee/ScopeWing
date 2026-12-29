package com.scopewing.security;

import com.scopewing.dto.RegisterRequest;
import com.scopewing.dto.UserProfileRequest;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.UserRepository;
import com.scopewing.service.AuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import java.util.Optional;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtService jwtService;

    @Test
    void registrationNormalizesEmailAndStoresOnlyPasswordHash() {
        AuthService service = new AuthService(userRepository, passwordEncoder, jwtService);
        when(userRepository.existsByEmail("person@example.com")).thenReturn(false);
        when(passwordEncoder.encode("a-unique-password")).thenReturn("bcrypt-hash");
        when(userRepository.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtService.createToken("person@example.com")).thenReturn("signed-token");

        var result = service.register(new RegisterRequest("Investor Name", " Person@Example.com ",
                "a-unique-password"));

        ArgumentCaptor<UserAccount> saved = ArgumentCaptor.forClass(UserAccount.class);
        verify(userRepository).save(saved.capture());
        assertEquals("person@example.com", saved.getValue().getEmail());
        assertEquals("bcrypt-hash", saved.getValue().getPasswordHash());
        assertEquals("signed-token", result.token());
        assertEquals("person@example.com", result.user().email());
        assertNull(result.user().phoneNumber());
        assertNull(result.user().city());
    }

    @Test
    void updatesOptionalPersonalDetailsWithoutChangingAccountEmail() {
        AuthService service = new AuthService(userRepository, passwordEncoder, jwtService);
        UserAccount user = new UserAccount("Old Name", "person@example.com", "bcrypt-hash");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var updated = service.updateProfile("person@example.com", new UserProfileRequest(
                " Updated Name ", " +91 98765 43210 ", " Bengaluru ", " Karnataka ",
                " 12 Example Road ", " Engineer "));

        assertEquals("Updated Name", updated.fullName());
        assertEquals("person@example.com", updated.email());
        assertEquals("+91 98765 43210", updated.phoneNumber());
        assertEquals("Bengaluru", updated.city());
        assertEquals("Karnataka", updated.state());
        assertEquals("12 Example Road", updated.address());
        assertEquals("Engineer", updated.occupation());
    }

    @Test
    void savesPersonalisedCheckPreferencesWithProfile() {
        AuthService service = new AuthService(userRepository, passwordEncoder, jwtService);
        UserAccount user = new UserAccount("Investor", "person@example.com", "bcrypt-hash");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var updated = service.updateProfile("person@example.com", new UserProfileRequest(
                "Investor", null, null, null, null, null,
                new java.math.BigDecimal("250"), new java.math.BigDecimal("1000"),
                new java.math.BigDecimal("30"), 50000L));

        assertEquals(new java.math.BigDecimal("250"), updated.preferredMaxPrice());
        assertEquals(new java.math.BigDecimal("1000"), updated.preferredMinMarketCapCr());
        assertEquals(new java.math.BigDecimal("30"), updated.preferredMaxPeRatio());
        assertEquals(50000L, updated.preferredMinDailyVolume());
    }

    @Test
    void clearsBlankOptionalPersonalDetails() {
        AuthService service = new AuthService(userRepository, passwordEncoder, jwtService);
        UserAccount user = new UserAccount("Investor Name", "person@example.com", "bcrypt-hash");
        user.updatePersonalDetails("Investor Name", "123", "City", "State", "Address", "Work");
        when(userRepository.findByEmail("person@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(UserAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

        var updated = service.updateProfile("person@example.com",
                new UserProfileRequest("Investor Name", " ", "", null, " ", ""));

        assertNull(updated.phoneNumber());
        assertNull(updated.city());
        assertNull(updated.state());
        assertNull(updated.address());
        assertNull(updated.occupation());
    }

    @Test
    void rejectsPasswordsThatExceedBcryptByteLimit() {
        AuthService service = new AuthService(userRepository, passwordEncoder, jwtService);
        when(userRepository.existsByEmail("person@example.com")).thenReturn(false);

        assertThrows(ResponseStatusException.class, () -> service.register(new RegisterRequest(
                "Investor Name", "person@example.com", "é".repeat(40))));
    }
}
