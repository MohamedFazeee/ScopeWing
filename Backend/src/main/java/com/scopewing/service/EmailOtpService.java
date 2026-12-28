package com.scopewing.service;

import com.scopewing.dto.AuthResponse;
import com.scopewing.dto.OtpVerificationRequest;
import com.scopewing.dto.RegisterRequest;
import com.scopewing.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class EmailOtpService {

    private static final long OTP_LIFETIME_SECONDS = 5 * 60;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, PendingRegistration> pendingRegistrations = new ConcurrentHashMap<>();
    private final UserRepository userRepository;
    private final AuthService authService;
    private final JavaMailSender mailSender;

    public EmailOtpService(UserRepository userRepository, AuthService authService, JavaMailSender mailSender) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.mailSender = mailSender;
    }

    public void sendOtp(RegisterRequest request) {
        String email = AuthService.normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists.");
        }

        String otp = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        PendingRegistration pending = new PendingRegistration(
                request.fullName().trim(),
                email,
                authService.hashPassword(request.password()),
                otp,
                Instant.now().plusSeconds(OTP_LIFETIME_SECONDS)
        );
        pendingRegistrations.put(email, pending);

        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(email);
        message.setSubject("Your ScopeWing verification code");
        message.setText("Your ScopeWing verification code is " + otp
                + ". It expires in 5 minutes. If you did not request this code, you can ignore this email.");
        try {
            mailSender.send(message);
        } catch (MailException exception) {
            pendingRegistrations.remove(email, pending);
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "The verification email could not be sent. Please try again later."
            );
        }
    }

    public AuthResponse verifyOtp(OtpVerificationRequest request) {
        String email = AuthService.normalizeEmail(request.email());
        PendingRegistration pending = pendingRegistrations.get(email);
        if (pending == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No active verification code exists for this email.");
        }

        synchronized (pending) {
            if (pendingRegistrations.get(email) != pending) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No active verification code exists for this email.");
            }
            if (!Instant.now().isBefore(pending.expiresAt())) {
                pendingRegistrations.remove(email, pending);
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The verification code has expired. Request a new code.");
            }
            if (!pending.otp().equals(request.otp())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The verification code is incorrect.");
            }

            AuthResponse response = authService.completeVerifiedRegistration(
                    pending.fullName(), pending.email(), pending.passwordHash());
            pendingRegistrations.remove(email, pending);
            return response;
        }
    }

    private record PendingRegistration(
            String fullName,
            String email,
            String passwordHash,
            String otp,
            Instant expiresAt
    ) {}
}
