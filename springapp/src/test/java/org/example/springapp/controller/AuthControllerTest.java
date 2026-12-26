package org.example.springapp.controller;

import org.example.springapp.entity.User;
import org.example.springapp.repository.UserRepository;
import org.example.springapp.service.EmailDeliveryException;
import org.example.springapp.service.GlobalRateLimitException;
import org.example.springapp.service.EmailVerificationService;
import org.example.springapp.service.EmailVerificationService.VerificationIssuedResult;
import org.example.springapp.service.EmailVerificationService.VerificationStatusResult;
import org.example.springapp.service.RateLimitService;
import org.example.springapp.service.RateLimitService.RateLimitResult;
import org.example.springapp.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    private MockMvc mockMvc;

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtUtil jwtUtil;

    @Mock
    private EmailVerificationService emailVerificationService;

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AuthController authController;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(authController).build();
        lenient().when(emailVerificationService.normalizeEmail(anyString()))
                .thenAnswer(inv -> {
                    String s = inv.getArgument(0);
                    return s == null ? "" : s.trim().toLowerCase();
                });
        lenient().when(emailVerificationService.isValidEmail(anyString()))
                .thenAnswer(inv -> {
                    String s = inv.getArgument(0);
                    return s != null && s.contains("@") && s.contains(".");
                });
    }

    @Test
    void sendVerificationReturns503WhenProviderNotConfigured() throws Exception {
        when(rateLimitService.checkSendVerification(anyString(), anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.issueVerification("user@example.com"))
                .thenThrow(new EmailDeliveryException("Email service is not configured", true));

        mockMvc.perform(post("/api/auth/send-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Email service is not configured"));
    }

    @Test
    void sendVerificationReturns502WhenDeliveryFails() throws Exception {
        when(rateLimitService.checkSendVerification(anyString(), anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.issueVerification("user@example.com"))
                .thenThrow(new EmailDeliveryException("Provider HTTP 500", false));

        mockMvc.perform(post("/api/auth/send-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("Provider HTTP 500"));
    }

    @Test
    void sendVerificationReturns429WhenRateLimited() throws Exception {
        when(rateLimitService.checkSendVerification(anyString(), anyString()))
                .thenReturn(RateLimitResult.deny(45, "Please wait 45 seconds."));

        mockMvc.perform(post("/api/auth/send-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "45"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(45));
    }

    @Test
    void sendVerificationReturns429WhenGlobalDailyQuotaExceeded() throws Exception {
        when(rateLimitService.checkSendVerification(anyString(), anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.issueVerification("user@example.com"))
                .thenThrow(new GlobalRateLimitException("Daily email sending limit reached.", 3600));

        mockMvc.perform(post("/api/auth/send-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"))
                .andExpect(jsonPath("$.retryAfterSeconds").value(3600));
    }

    @Test
    void sendVerificationReturns200WithRequestIdOnSuccess() throws Exception {
        when(rateLimitService.checkSendVerification(anyString(), anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.issueVerification("user@example.com"))
                .thenReturn(new VerificationIssuedResult("req-123", 15));

        mockMvc.perform(post("/api/auth/send-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value("req-123"))
                .andExpect(jsonPath("$.expiresInMinutes").value(15));
    }

    @Test
    void verifyEmailReturns200WhenValidAnd400WhenInvalid() throws Exception {
        when(rateLimitService.checkVerifyEmail(anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.verifyEmail("user@example.com", "good-tok"))
                .thenReturn("Email verified successfully!");
        when(emailVerificationService.verifyEmail("user@example.com", "bad-tok"))
                .thenThrow(new IllegalArgumentException("Invalid verification link."));

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"token\":\"good-tok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));

        mockMvc.perform(post("/api/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"token\":\"bad-tok\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.verified").value(false));
    }

    @Test
    void verificationStatusReturnsBackendState() throws Exception {
        when(rateLimitService.checkVerificationStatus(anyString())).thenReturn(RateLimitResult.allow());
        when(emailVerificationService.getVerificationStatus("user@example.com", "req-123"))
                .thenReturn(new VerificationStatusResult(true, false, false, true));

        mockMvc.perform(get("/api/auth/verification-status")
                        .param("email", "user@example.com")
                        .param("requestId", "req-123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.expired").value(false))
                .andExpect(jsonPath("$.used").value(false));
    }

    @Test
    void registerRequiresBackendVerificationAndAllowsOnlyUserRole() throws Exception {
        when(userRepository.findByUsername("alice")).thenReturn(Optional.empty());
        doThrow(new IllegalArgumentException("Please verify your email address before registering."))
                .when(emailVerificationService).consumeVerifiedToken("alice@example.com", "missing");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"pw1234\",\"email\":\"alice@example.com\",\"role\":\"user\",\"verificationRequestId\":\"missing\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Please verify your email address before registering."));

        verify(userRepository, never()).save(any());

        // Public registration MUST reject admin and officer roles
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"badadmin\",\"password\":\"pw1234\",\"email\":\"bad@example.com\",\"role\":\"admin\",\"verificationRequestId\":\"req-ok\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"badofficer\",\"password\":\"pw1234\",\"email\":\"bad@example.com\",\"role\":\"officer\",\"verificationRequestId\":\"req-ok\"}"))
                .andExpect(status().isForbidden());

        verify(userRepository, never()).save(any());

        // Valid public User registration succeeds
        when(userRepository.findByUsername("carol")).thenReturn(Optional.empty());
        doNothing().when(emailVerificationService).consumeVerifiedToken("carol@example.com", "req-ok");
        when(passwordEncoder.encode("pw1234")).thenReturn("hashed");
        User saved = new User();
        saved.setId(7L);
        saved.setUsername("carol");
        saved.setRole("user");
        saved.setActive(true);
        when(userRepository.save(any(User.class))).thenReturn(saved);
        when(jwtUtil.generateToken("carol", "user")).thenReturn("jwt-tok");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"carol\",\"password\":\"pw1234\",\"email\":\"carol@example.com\",\"role\":\"user\",\"verificationRequestId\":\"req-ok\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(7))
                .andExpect(jsonPath("$.token").value("jwt-tok"));
    }

    @Test
    void loginRejectsDeactivatedAccount() throws Exception {
        User inactive = new User();
        inactive.setId(9L);
        inactive.setUsername("deleteduser");
        inactive.setPassword("hashed");
        inactive.setRole("user");
        inactive.setActive(false);

        when(userRepository.findByUsername("deleteduser")).thenReturn(Optional.of(inactive));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"deleteduser\",\"password\":\"pw1234\",\"role\":\"user\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void registerReturns409WhenUsernameExists() throws Exception {
        User existing = new User();
        existing.setUsername("taken");
        when(userRepository.findByUsername("taken")).thenReturn(Optional.of(existing));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"taken\",\"password\":\"pw1234\",\"email\":\"taken@example.com\",\"role\":\"user\",\"verificationRequestId\":\"req-1\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Username already exists"));
    }
}
