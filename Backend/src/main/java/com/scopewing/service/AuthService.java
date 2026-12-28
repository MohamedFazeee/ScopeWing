package com.scopewing.service;

import com.scopewing.dto.AuthResponse;
import com.scopewing.dto.LoginRequest;
import com.scopewing.dto.RegisterRequest;
import com.scopewing.dto.UserDto;
import com.scopewing.dto.UserProfileRequest;
import com.scopewing.model.UserAccount;
import com.scopewing.repository.UserRepository;
import com.scopewing.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        UserAccount user = new UserAccount(
                request.fullName().trim(), email, hashPassword(request.password()));
        return createSession(userRepository.save(user));
    }

    AuthResponse completeVerifiedRegistration(String fullName, String email, String passwordHash) {
        String normalizedEmail = normalizeEmail(email);
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }
        UserAccount user = new UserAccount(fullName.trim(), normalizedEmail, passwordHash);
        return createSession(userRepository.save(user));
    }

    String hashPassword(String password) {
        ensureBcryptLength(password);
        return passwordEncoder.encode(password);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        UserAccount user = userRepository.findByEmail(normalizeEmail(request.email()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect."));
        ensureBcryptLength(request.password());
        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
        }
        return createSession(user);
    }

    @Transactional(readOnly = true)
    public UserDto getProfile(String email) {
        return UserDto.from(findUser(email));
    }

    @Transactional
    public UserDto updateProfile(String email, UserProfileRequest request) {
        UserAccount user = findUser(email);
        user.updatePersonalDetails(
                request.fullName().trim(),
                cleanOptional(request.phoneNumber()),
                cleanOptional(request.city()),
                cleanOptional(request.state()),
                cleanOptional(request.address()),
                cleanOptional(request.occupation())
        );
        return UserDto.from(userRepository.save(user));
    }

    private UserAccount findUser(String email) {
        return userRepository.findByEmail(normalizeEmail(email))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
    }

    private AuthResponse createSession(UserAccount user) {
        return new AuthResponse(jwtService.createToken(user.getEmail()), UserDto.from(user));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String cleanOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void ensureBcryptLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password must be at most 72 UTF-8 bytes.");
        }
    }
}
