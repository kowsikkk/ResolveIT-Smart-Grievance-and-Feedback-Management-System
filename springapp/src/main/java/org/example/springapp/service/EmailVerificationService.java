package org.example.springapp.service;

import org.example.springapp.entity.EmailVerificationToken;
import org.example.springapp.repository.EmailVerificationTokenRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class EmailVerificationService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    );
    private static final int MAX_EMAIL_LENGTH = 254;
    private static final int TOKEN_BYTE_LENGTH = 32;

    private final EmailVerificationTokenRepository tokenRepository;
    private final EmailService emailService;
    private final EmailSendQuotaService quotaService;
    private final long expiryMinutes;
    private final long postVerifyExpiryMinutes;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public EmailVerificationService(
            EmailVerificationTokenRepository tokenRepository,
            EmailService emailService,
            EmailSendQuotaService quotaService,
            @Value("${app.email.verification-expiry-minutes:15}") long expiryMinutes,
            @Value("${app.email.post-verify-expiry-minutes:30}") long postVerifyExpiryMinutes
    ) {
        this(tokenRepository, emailService, quotaService, expiryMinutes, postVerifyExpiryMinutes, Clock.systemUTC());
    }

    EmailVerificationService(
            EmailVerificationTokenRepository tokenRepository,
            EmailService emailService,
            EmailSendQuotaService quotaService,
            long expiryMinutes,
            long postVerifyExpiryMinutes,
            Clock clock
    ) {
        this.tokenRepository = tokenRepository;
        this.emailService = emailService;
        this.quotaService = quotaService;
        this.expiryMinutes = Math.max(1, expiryMinutes);
        this.postVerifyExpiryMinutes = Math.max(5, postVerifyExpiryMinutes);
        this.clock = clock;
    }

    public String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isValidEmail(String email) {
        String normalized = normalizeEmail(email);
        return !normalized.isEmpty()
                && normalized.length() <= MAX_EMAIL_LENGTH
                && EMAIL_PATTERN.matcher(normalized).matches();
    }

    @Transactional
    public VerificationIssuedResult issueVerification(String rawEmail) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email)) {
            throw new IllegalArgumentException("Please provide a valid email address.");
        }

        Instant now = Instant.now(clock);
        quotaService.reserveDailySlot();
        tokenRepository.deleteByExpiresAtBefore(now);

        // Invalidate any previously issued unused tokens for this email so only the newest link is valid.
        List<EmailVerificationToken> existingTokens = tokenRepository.findByEmailAndUsedFalse(email);
        for (EmailVerificationToken existing : existingTokens) {
            existing.setUsed(true);
            existing.setUsedAt(now);
        }
        if (!existingTokens.isEmpty()) {
            tokenRepository.saveAll(existingTokens);
        }

        String rawToken = generateRawToken();
        String requestId = UUID.randomUUID().toString();

        EmailVerificationToken entity = new EmailVerificationToken();
        entity.setEmail(email);
        entity.setRequestId(requestId);
        entity.setTokenHash(hashToken(rawToken));
        entity.setCreatedAt(now);
        entity.setExpiresAt(now.plus(Duration.ofMinutes(expiryMinutes)));
        entity.setVerified(false);
        entity.setUsed(false);

        tokenRepository.save(entity);

        // Send synchronously: if delivery fails, EmailDeliveryException rolls back the DB changes
        // and the caller never reports a false success.
        emailService.sendVerificationEmail(email, rawToken, expiryMinutes);

        return new VerificationIssuedResult(requestId, expiryMinutes);
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public String verifyEmail(String rawEmail, String rawToken) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email) || rawToken == null || rawToken.isBlank()) {
            throw new IllegalArgumentException("Email and verification token are required.");
        }

        String tokenHash = hashToken(rawToken.trim());
        EmailVerificationToken token = tokenRepository.findByEmailAndTokenHash(email, tokenHash)
                .orElseThrow(() -> new IllegalArgumentException("Invalid verification link. Please request a new one."));

        Instant now = Instant.now(clock);
        if (token.isUsed()) {
            throw new IllegalArgumentException("This verification link has already been used.");
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw new IllegalArgumentException("This verification link has expired. Please request a new one.");
        }
        if (token.isVerified()) {
            return "Email is already verified. You can complete your registration.";
        }

        token.setVerified(true);
        token.setVerifiedAt(now);
        Instant postVerifyExpiry = now.plus(Duration.ofMinutes(postVerifyExpiryMinutes));
        if (postVerifyExpiry.isAfter(token.getExpiresAt())) {
            token.setExpiresAt(postVerifyExpiry);
        }
        tokenRepository.save(token);

        return "Email verified successfully!";
    }

    @Transactional(readOnly = true)
    public VerificationStatusResult getVerificationStatus(String rawEmail, String requestId) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email) || requestId == null || requestId.isBlank()) {
            return new VerificationStatusResult(false, false, false, false);
        }

        Optional<EmailVerificationToken> opt = tokenRepository.findByEmailAndRequestId(email, requestId.trim());
        if (opt.isEmpty()) {
            return new VerificationStatusResult(false, false, false, false);
        }

        EmailVerificationToken token = opt.get();
        Instant now = Instant.now(clock);
        boolean expired = !token.getExpiresAt().isAfter(now);
        boolean used = token.isUsed();
        boolean verified = token.isVerified() && !expired && !used;

        return new VerificationStatusResult(verified, expired, used, true);
    }

    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void consumeVerifiedToken(String rawEmail, String requestId) {
        String email = normalizeEmail(rawEmail);
        if (!isValidEmail(email) || requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("Email verification is required before registration.");
        }

        EmailVerificationToken token = tokenRepository.findByEmailAndRequestId(email, requestId.trim())
                .orElseThrow(() -> new IllegalArgumentException("Email verification is required before registration."));

        Instant now = Instant.now(clock);
        if (token.isUsed()) {
            throw new IllegalArgumentException("Email verification has already been used. Please verify again.");
        }
        if (!token.isVerified()) {
            throw new IllegalArgumentException("Please verify your email address before registering.");
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw new IllegalArgumentException("Email verification has expired. Please verify your email again.");
        }

        token.setUsed(true);
        token.setUsedAt(now);
        tokenRepository.save(token);
    }

    private String generateRawToken() {
        byte[] bytes = new byte[TOKEN_BYTE_LENGTH];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hashToken(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }

    public record VerificationIssuedResult(String requestId, long expiresInMinutes) {}

    public record VerificationStatusResult(boolean verified, boolean expired, boolean used, boolean valid) {}
}
