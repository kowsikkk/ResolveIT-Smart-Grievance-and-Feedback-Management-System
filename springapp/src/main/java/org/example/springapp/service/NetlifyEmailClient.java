package org.example.springapp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Sends ResolveIT verification emails through the secret-protected Netlify Gmail SMTP relay.
 * Only supports the fixed verification email template; arbitrary emails are rejected.
 */
@Component
@ConditionalOnProperty(name = "app.email.provider", havingValue = "netlify")
public class NetlifyEmailClient implements TransactionalEmailClient {

    private static final Logger log = LoggerFactory.getLogger(NetlifyEmailClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String relayUrl;
    private final String relaySecret;
    private final Duration readTimeout;

    @Autowired
    public NetlifyEmailClient(
            ObjectMapper objectMapper,
            @Value("${app.email.relay-url:}") String relayUrl,
            @Value("${app.email.relay-secret:}") String relaySecret,
            @Value("${app.email.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.email.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                        .build(),
                relayUrl,
                relaySecret,
                Duration.ofMillis(readTimeoutMs)
        );
    }

    NetlifyEmailClient(
            ObjectMapper objectMapper,
            HttpClient httpClient,
            String relayUrl,
            String relaySecret,
            Duration readTimeout
    ) {
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.relayUrl = relayUrl == null ? "" : relayUrl.trim();
        this.relaySecret = relaySecret == null ? "" : relaySecret.trim();
        this.readTimeout = readTimeout;
    }

    @Override
    public void sendTextEmail(String toEmail, String subject, String textContent) {
        log.warn("Netlify email relay rejected non-verification email request.");
        throw new EmailDeliveryException(
                "Netlify email relay accepts only the fixed ResolveIT verification email template.",
                true
        );
    }

    @Override
    public void sendVerificationEmail(
            String toEmail,
            String verificationToken,
            long expiryMinutes,
            String subject,
            String textContent
    ) {
        if (relayUrl.isEmpty() || relaySecret.isEmpty()) {
            log.error("Email delivery skipped: missing EMAIL_RELAY_URL or EMAIL_RELAY_SECRET configuration.");
            throw new EmailDeliveryException(
                    "Email relay service is not configured on the server. Please contact the administrator.",
                    true
            );
        }
        if (!relayUrl.startsWith("https://") && !relayUrl.startsWith("http://")) {
            log.error("Email delivery skipped: invalid EMAIL_RELAY_URL configuration.");
            throw new EmailDeliveryException(
                    "Email relay URL is not configured properly.",
                    true
            );
        }

        try {
            Map<String, Object> payload = Map.of(
                    "type", "verification",
                    "to", toEmail,
                    "verificationToken", verificationToken,
                    "expiryMinutes", expiryMinutes
            );
            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(relayUrl))
                    .timeout(readTimeout)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .header("x-email-relay-secret", relaySecret)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int statusCode = response.statusCode();

            if (statusCode == 401 || statusCode == 403 || statusCode == 500 || statusCode == 503) {
                log.error("Email relay rejected or reported misconfiguration (HTTP {}).", statusCode);
                throw new EmailDeliveryException(
                        "Email relay authentication or configuration failed (HTTP " + statusCode + ").",
                        true
                );
            }
            if (statusCode < 200 || statusCode >= 300) {
                String errorCode = extractSafeErrorCode(response.body());
                log.error("Email relay failed delivery (HTTP {}, code={}).", statusCode, errorCode);
                throw new EmailDeliveryException(
                        "Failed to deliver verification email via relay (HTTP " + statusCode + ").",
                        false
                );
            }
            if (!isAcceptedResponse(response.body())) {
                log.error("Email relay returned 2xx without accepted=true.");
                throw new EmailDeliveryException(
                        "Email relay did not confirm verification email acceptance.",
                        false
                );
            }
        } catch (EmailDeliveryException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Email relay request was interrupted.");
            throw new EmailDeliveryException("Email delivery was interrupted. Please try again.", false, e);
        } catch (IOException e) {
            log.error("Email relay network error: {}", e.getClass().getSimpleName());
            throw new EmailDeliveryException("Unable to reach email relay service. Please try again later.", false, e);
        } catch (IllegalArgumentException e) {
            log.error("Invalid email relay configuration: {}", e.getClass().getSimpleName());
            throw new EmailDeliveryException("Email relay configuration is invalid.", true, e);
        }
    }

    private boolean isAcceptedResponse(String body) {
        if (body == null || body.isBlank()) {
            return false;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            return node.path("ok").asBoolean(false) && node.path("accepted").asBoolean(false);
        } catch (Exception ignored) {
            return false;
        }
    }

    private String extractSafeErrorCode(String body) {
        if (body == null || body.isBlank()) {
            return "unknown";
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            String code = node.path("errorCode").asText("");
            return code.isBlank() ? "relay_error" : code;
        } catch (Exception ignored) {
            return "relay_error";
        }
    }
}
