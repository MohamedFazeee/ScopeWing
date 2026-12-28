package com.scopewing.service;

import com.scopewing.dto.AuthResponse;
import com.scopewing.dto.OtpVerificationRequest;
import com.scopewing.dto.RegisterRequest;
import com.scopewing.dto.UserDto;
import com.scopewing.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailOtpServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private AuthService authService;
    @Mock private JavaMailSender mailSender;

    @Test
    void verifiesOtpAndCompletesRegistrationForNormalizedEmail() {
        EmailOtpService service = new EmailOtpService(userRepository, authService, mailSender);
        when(userRepository.existsByEmail("person@example.com")).thenReturn(false);
        when(authService.hashPassword("a-unique-password")).thenReturn("bcrypt-hash");
        RegisterRequest registration = new RegisterRequest(
                "Investor Name", "Person@Example.com", "a-unique-password");
        service.sendOtp(registration);

        ArgumentCaptor<SimpleMailMessage> sentEmail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(sentEmail.capture());
        assertEquals("person@example.com", sentEmail.getValue().getTo()[0]);
        String otp = sentEmail.getValue().getText().replaceAll("(?s).* is (\\d{6})\\..*", "$1");
        assertEquals(6, otp.length());

        AuthResponse expected = new AuthResponse("signed-token",
                new UserDto("Investor Name", "person@example.com", null, null, null, null, null));
        when(authService.completeVerifiedRegistration("Investor Name", "person@example.com", "bcrypt-hash"))
                .thenReturn(expected);

        AuthResponse response = service.verifyOtp(new OtpVerificationRequest("PERSON@EXAMPLE.COM", otp));

        assertEquals(expected, response);
        verify(authService).completeVerifiedRegistration("Investor Name", "person@example.com", "bcrypt-hash");
    }

    @Test
    void rejectsIncorrectOtpWithoutCompletingRegistration() {
        EmailOtpService service = new EmailOtpService(userRepository, authService, mailSender);
        when(userRepository.existsByEmail("person@example.com")).thenReturn(false);
        when(authService.hashPassword("a-unique-password")).thenReturn("bcrypt-hash");
        service.sendOtp(new RegisterRequest("Investor Name", "person@example.com", "a-unique-password"));
        ArgumentCaptor<SimpleMailMessage> sentEmail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(sentEmail.capture());
        String actualOtp = sentEmail.getValue().getText().replaceAll("(?s).* is (\\d{6})\\..*", "$1");
        String incorrectOtp = "000000".equals(actualOtp) ? "111111" : "000000";

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.verifyOtp(new OtpVerificationRequest("person@example.com", incorrectOtp)));

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
    }
}
