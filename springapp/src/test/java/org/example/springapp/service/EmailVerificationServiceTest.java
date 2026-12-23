package org.example.springapp.service;

import org.example.springapp.entity.EmailVerificationToken;
import org.example.springapp.repository.EmailVerificationTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-23T00:00:00Z");

    @Mock
    private EmailVerificationTokenRepository tokenRepository;

    @Mock
    private EmailService emailService;

    @Mock
    private EmailSendQuotaService quotaService;

    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        service = new EmailVerificationService(tokenRepository, emailService, quotaService, 15, 30, clock);
    }

    @Test
    void issueVerificationStoresHashedTokenAndInvalidatesPreviousTokens() {
        EmailVerificationToken oldToken = new EmailVerificationToken();
        oldToken.setEmail("user@example.com");
        oldToken.setUsed(false);

        when(tokenRepository.findByEmailAndUsedFalse("user@example.com")).thenReturn(List.of(oldToken));

        var result = service.issueVerification("  User@Example.COM ");

        verify(quotaService).reserveDailySlot();
        assertNotNull(result.requestId());
        assertEquals(15, result.expiresInMinutes());
        assertTrue(oldToken.isUsed());

        ArgumentCaptor<String> rawTokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendVerificationEmail(eq("user@example.com"), rawTokenCaptor.capture(), eq(15L));
        String rawToken = rawTokenCaptor.getValue();

        ArgumentCaptor<EmailVerificationToken> entityCaptor = ArgumentCaptor.forClass(EmailVerificationToken.class);
        verify(tokenRepository).save(entityCaptor.capture());
        EmailVerificationToken saved = entityCaptor.getValue();

        assertEquals("user@example.com", saved.getEmail());
        assertNotEquals(rawToken, saved.getTokenHash());
        assertEquals(EmailVerificationService.hashToken(rawToken), saved.getTokenHash());
        assertEquals(BASE_TIME.plus(Duration.ofMinutes(15)), saved.getExpiresAt());
        assertFalse(saved.isVerified());
        assertFalse(saved.isUsed());
    }

    @Test
    void verifyEmailMarksValidTokenVerified() {
        String rawToken = "valid-raw-token";
        EmailVerificationToken stored = new EmailVerificationToken();
        stored.setEmail("user@example.com");
        stored.setTokenHash(EmailVerificationService.hashToken(rawToken));
        stored.setExpiresAt(BASE_TIME.plus(Duration.ofMinutes(10)));
        stored.setVerified(false);
        stored.setUsed(false);

        when(tokenRepository.findByEmailAndTokenHash("user@example.com", EmailVerificationService.hashToken(rawToken)))
                .thenReturn(Optional.of(stored));

        String message = service.verifyEmail("USER@example.com", rawToken);

        assertEquals("Email verified successfully!", message);
        assertTrue(stored.isVerified());
        assertEquals(BASE_TIME, stored.getVerifiedAt());
        assertEquals(BASE_TIME.plus(Duration.ofMinutes(30)), stored.getExpiresAt());
        verify(tokenRepository).save(stored);
    }

    @Test
    void verifyEmailRejectsExpiredToken() {
        String rawToken = "expired-token";
        EmailVerificationToken stored = new EmailVerificationToken();
        stored.setEmail("user@example.com");
        stored.setTokenHash(EmailVerificationService.hashToken(rawToken));
        stored.setExpiresAt(BASE_TIME.minusSeconds(1));
        stored.setVerified(false);
        stored.setUsed(false);

        when(tokenRepository.findByEmailAndTokenHash("user@example.com", EmailVerificationService.hashToken(rawToken)))
                .thenReturn(Optional.of(stored));

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> service.verifyEmail("user@example.com", rawToken)
        );
        assertTrue(ex.getMessage().toLowerCase().contains("expired"));
        assertFalse(stored.isVerified());
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void consumeVerifiedTokenMarksUsedAndRejectsReuseOrUnverified() {
        EmailVerificationToken unverified = new EmailVerificationToken();
        unverified.setEmail("user@example.com");
        unverified.setRequestId("req-1");
        unverified.setVerified(false);
        unverified.setUsed(false);
        unverified.setExpiresAt(BASE_TIME.plus(Duration.ofMinutes(10)));

        when(tokenRepository.findByEmailAndRequestId("user@example.com", "req-1"))
                .thenReturn(Optional.of(unverified));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.consumeVerifiedToken("user@example.com", "req-1")
        );

        unverified.setVerified(true);
        service.consumeVerifiedToken("user@example.com", "req-1");
        assertTrue(unverified.isUsed());
        assertEquals(BASE_TIME, unverified.getUsedAt());

        assertThrows(
                IllegalArgumentException.class,
                () -> service.consumeVerifiedToken("user@example.com", "req-1")
        );
    }
}
