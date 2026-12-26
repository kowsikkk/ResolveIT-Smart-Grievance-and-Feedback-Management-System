package org.example.springapp.controller;

import jakarta.servlet.http.HttpServletRequest;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/api/auth")
@CrossOrigin(origins = {
        "http://localhost:3000",
        "https://resolveit-frontend-swart.vercel.app"
})
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    private static final Set<String> PRIVILEGED_ROLES = Set.of("admin", "officer");
    private static final int MIN_PASSWORD_LENGTH = 6;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private EmailVerificationService emailVerificationService;

    @Autowired
    private RateLimitService rateLimitService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {
        if (request.username == null || request.password == null || request.role == null) {
            return ResponseEntity.badRequest().body(new LoginResponse("Username, password and role are required", null));
        }

        Optional<User> user = userRepository.findByUsername(request.username);

        if (user.isPresent()
                && user.get().isActive()
                && passwordEncoder.matches(request.password, user.get().getPassword())
                && user.get().getRole().equals(request.role)) {
            String token = jwtUtil.generateToken(user.get().getUsername(), user.get().getRole());
            return ResponseEntity.ok(new LoginResponse("Login successful", user.get().getId(), token));
        }

        return ResponseEntity.badRequest().body(new LoginResponse("Invalid credentials or role", null));
    }

    @PostMapping("/send-verification")
    public ResponseEntity<?> sendVerification(@RequestBody EmailRequest request, HttpServletRequest httpRequest) {
        String normalizedEmail = emailVerificationService.normalizeEmail(request != null ? request.email : null);
        if (!emailVerificationService.isValidEmail(normalizedEmail)) {
            return ResponseEntity.badRequest().body(new SimpleResponse("Please provide a valid email address."));
        }

        String clientIp = extractClientIp(httpRequest);
        RateLimitResult rateLimit = rateLimitService.checkSendVerification(normalizedEmail, clientIp);
        if (!rateLimit.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(rateLimit.retryAfterSeconds()))
                    .body(new RateLimitResponse(rateLimit.message(), rateLimit.retryAfterSeconds()));
        }

        try {
            VerificationIssuedResult issued = emailVerificationService.issueVerification(normalizedEmail);
            return ResponseEntity.ok(new SendVerificationResponse(
                    "Verification email sent successfully. Please check your inbox.",
                    issued.requestId(),
                    issued.expiresInMinutes()
            ));
        } catch (GlobalRateLimitException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(e.getRetryAfterSeconds()))
                    .body(new RateLimitResponse(e.getMessage(), e.getRetryAfterSeconds()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new SimpleResponse(e.getMessage()));
        } catch (EmailDeliveryException e) {
            HttpStatus status = e.isConfigurationError()
                    ? HttpStatus.SERVICE_UNAVAILABLE
                    : HttpStatus.BAD_GATEWAY;
            log.warn("Verification email delivery failed (status={}): {}", status.value(), e.getMessage());
            return ResponseEntity.status(status).body(new SimpleResponse(e.getMessage()));
        } catch (Exception e) {
            log.error("Unexpected error while sending verification email: {}", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new SimpleResponse("Failed to send verification email. Please try again later."));
        }
    }

    @PostMapping("/verify-email")
    public ResponseEntity<?> verifyEmail(@RequestBody VerifyEmailRequest request, HttpServletRequest httpRequest) {
        String clientIp = extractClientIp(httpRequest);
        RateLimitResult rateLimit = rateLimitService.checkVerifyEmail(clientIp);
        if (!rateLimit.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(rateLimit.retryAfterSeconds()))
                    .body(new VerifyEmailResponse(rateLimit.message(), false));
        }

        if (request == null) {
            return ResponseEntity.badRequest().body(new VerifyEmailResponse("Email and verification token are required.", false));
        }

        try {
            String message = emailVerificationService.verifyEmail(request.email, request.token);
            return ResponseEntity.ok(new VerifyEmailResponse(message, true));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new VerifyEmailResponse(e.getMessage(), false));
        } catch (Exception e) {
            log.error("Unexpected error while verifying email: {}", e.getClass().getSimpleName());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(new VerifyEmailResponse("Unable to verify email right now. Please try again later.", false));
        }
    }

    @GetMapping("/verification-status")
    public ResponseEntity<?> getVerificationStatus(
            @RequestParam("email") String email,
            @RequestParam("requestId") String requestId,
            HttpServletRequest httpRequest
    ) {
        String clientIp = extractClientIp(httpRequest);
        RateLimitResult rateLimit = rateLimitService.checkVerificationStatus(clientIp);
        if (!rateLimit.allowed()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(rateLimit.retryAfterSeconds()))
                    .body(new RateLimitResponse(rateLimit.message(), rateLimit.retryAfterSeconds()));
        }

        if (email == null || email.isBlank() || requestId == null || requestId.isBlank()) {
            return ResponseEntity.badRequest().body(new SimpleResponse("Email and requestId are required."));
        }

        VerificationStatusResult status = emailVerificationService.getVerificationStatus(email, requestId);
        return ResponseEntity.ok(new VerificationStatusResponse(
                status.verified(),
                status.expired(),
                status.used(),
                status.valid()
        ));
    }

    @PostMapping("/register")
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public ResponseEntity<?> register(@RequestBody RegisterRequest request) {
        if (request == null
                || request.username == null || request.username.isBlank()
                || request.password == null || request.password.isBlank()
                || request.email == null || request.email.isBlank()) {
            return ResponseEntity.badRequest().body(new LoginResponse("All fields are required", null));
        }

        // Public registration is strictly limited to User accounts.
        if (request.role != null && !request.role.isBlank()) {
            String requestedRole = request.role.trim().toLowerCase(Locale.ROOT);
            if (PRIVILEGED_ROLES.contains(requestedRole)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(new LoginResponse("Public registration is only allowed for User accounts. Officer and Admin accounts must be created by an administrator.", null));
            }
            if (!"user".equals(requestedRole)) {
                return ResponseEntity.badRequest().body(new LoginResponse("Invalid role selected", null));
            }
        }

        String trimmedUsername = request.username.trim();
        if (trimmedUsername.length() < 3 || trimmedUsername.length() > 50) {
            return ResponseEntity.badRequest().body(new LoginResponse("Username must be between 3 and 50 characters", null));
        }
        if (request.password.length() < MIN_PASSWORD_LENGTH) {
            return ResponseEntity.badRequest().body(new LoginResponse("Password must be at least " + MIN_PASSWORD_LENGTH + " characters", null));
        }
        if (userRepository.findByUsername(trimmedUsername).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new LoginResponse("Username already exists", null));
        }

        String normalizedEmail = emailVerificationService.normalizeEmail(request.email);
        if (!emailVerificationService.isValidEmail(normalizedEmail)) {
            return ResponseEntity.badRequest().body(new LoginResponse("Please provide a valid email address.", null));
        }

        try {
            emailVerificationService.consumeVerifiedToken(normalizedEmail, request.verificationRequestId);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new LoginResponse(e.getMessage(), null));
        }

        User user = new User();
        user.setUsername(trimmedUsername);
        user.setPassword(passwordEncoder.encode(request.password));
        user.setEmail(normalizedEmail);
        user.setRole("user");
        user.setActive(true);

        User savedUser = userRepository.save(user);
        String token = jwtUtil.generateToken(savedUser.getUsername(), savedUser.getRole());
        return ResponseEntity.ok(new LoginResponse("Registration successful", savedUser.getId(), token));
    }

    private String extractClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            int commaIndex = forwardedFor.indexOf(',');
            String firstIp = commaIndex >= 0 ? forwardedFor.substring(0, commaIndex) : forwardedFor;
            if (!firstIp.isBlank()) {
                return firstIp.trim();
            }
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }

    static class LoginRequest {
        public String username;
        public String password;
        public String role;
    }

    static class RegisterRequest {
        public String username;
        public String password;
        public String email;
        public String role;
        public String verificationRequestId;
    }

    static class EmailRequest {
        public String email;
    }

    static class VerifyEmailRequest {
        public String email;
        public String token;
    }

    static class SimpleResponse {
        public String message;

        public SimpleResponse(String message) {
            this.message = message;
        }
    }

    static class RateLimitResponse {
        public String message;
        public long retryAfterSeconds;

        public RateLimitResponse(String message, long retryAfterSeconds) {
            this.message = message;
            this.retryAfterSeconds = retryAfterSeconds;
        }
    }

    static class SendVerificationResponse {
        public String message;
        public String requestId;
        public long expiresInMinutes;

        public SendVerificationResponse(String message, String requestId, long expiresInMinutes) {
            this.message = message;
            this.requestId = requestId;
            this.expiresInMinutes = expiresInMinutes;
        }
    }

    static class VerifyEmailResponse {
        public String message;
        public boolean verified;

        public VerifyEmailResponse(String message, boolean verified) {
            this.message = message;
            this.verified = verified;
        }
    }

    static class VerificationStatusResponse {
        public boolean verified;
        public boolean expired;
        public boolean used;
        public boolean valid;

        public VerificationStatusResponse(boolean verified, boolean expired, boolean used, boolean valid) {
            this.verified = verified;
            this.expired = expired;
            this.used = used;
            this.valid = valid;
        }
    }

    static class LoginResponse {
        public String message;
        public Long userId;
        public String token;

        public LoginResponse(String message, Long userId) {
            this.message = message;
            this.userId = userId;
        }

        public LoginResponse(String message, Long userId, String token) {
            this.message = message;
            this.userId = userId;
            this.token = token;
        }
    }
}
