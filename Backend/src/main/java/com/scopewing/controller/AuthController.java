package com.scopewing.controller;

import com.scopewing.dto.AuthResponse;
import com.scopewing.dto.LoginRequest;
import com.scopewing.dto.MessageResponse;
import com.scopewing.dto.OtpVerificationRequest;
import com.scopewing.dto.RegisterRequest;
import com.scopewing.dto.UserDto;
import com.scopewing.dto.UserProfileRequest;
import com.scopewing.service.AuthService;
import com.scopewing.service.EmailOtpService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final EmailOtpService emailOtpService;

    public AuthController(AuthService authService, EmailOtpService emailOtpService) {
        this.authService = authService;
        this.emailOtpService = emailOtpService;
    }

    @PostMapping("/send-otp")
    public MessageResponse sendOtp(@Valid @RequestBody RegisterRequest request) {
        emailOtpService.sendOtp(request);
        return new MessageResponse("Verification code sent. It expires in 5 minutes.");
    }

    @PostMapping("/verify-otp")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse verifyOtp(@Valid @RequestBody OtpVerificationRequest request) {
        return emailOtpService.verifyOtp(request);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @GetMapping("/me")
    public UserDto getProfile(Authentication authentication) {
        return authService.getProfile(authentication.getName());
    }

    @PutMapping("/me")
    public UserDto updateProfile(Authentication authentication, @Valid @RequestBody UserProfileRequest request) {
        return authService.updateProfile(authentication.getName(), request);
    }
}
