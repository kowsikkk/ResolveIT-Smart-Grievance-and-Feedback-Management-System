package org.example.springapp.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnExpression("!'mock'.equalsIgnoreCase('${app.email.provider:brevo}') && !'netlify'.equalsIgnoreCase('${app.email.provider:brevo}')")
public class BrevoEmailClient implements TransactionalEmailClient {

    private static final Logger log = LoggerFactory.getLogger(BrevoEmailClient.class);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String provider;
    private final String apiKey;
    private final String apiUrl;
    private final String fromAddress;
    private final String fromName;
    private final Duration readTimeout;

    @Autowired
    public BrevoEmailClient(
            ObjectMapper objectMapper,
            @Value("${app.email.provider:brevo}") String provider,
            @Value("${app.email.api-key:}") String apiKey,
            @Value("${app.email.api-url:https://api.brevo.com/v3/smtp/email}") String apiUrl,
            @Value("${app.email.from-address:}") String fromAddress,
            @Value("${app.email.from-name:ResolveIT}") String fromName,
            @Value("${app.email.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.email.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                        .build(),
                provider,
                apiKey,
                apiUrl,
                fromAddress,
                fromName,
                Duration.ofMillis(readTimeoutMs)
        );
    }

    BrevoEmailClient(
            ObjectMapper objectMapper,
            HttpClient httpClient,
            String provider,
            String apiKey,
            String apiUrl,
            String fromAddress,
            String fromName,
            Duration readTimeout
    ) {
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
        this.provider = provider == null ? "" : provider.trim().toLowerCase();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.apiUrl = apiUrl == null ? "" : apiUrl.trim();
        this.fromAddress = fromAddress == null ? "" : fromAddress.trim();
        this.fromName = (fromName == null || fromName.isBlank()) ? "ResolveIT" : fromName.trim();
        this.readTimeout = readTimeout;
    }

    @Override
    public void sendTextEmail(String toEmail, String subject, String textContent) {
        if (!"brevo".equals(provider)) {
            throw new EmailDeliveryException(
                    "Unsupported email provider configured: " + provider,
                    true
            );
        }
        if (apiKey.isEmpty() || fromAddress.isEmpty()) {
            log.error("Email delivery skipped: missing BREVO_API_KEY or EMAIL_FROM configuration.");
            throw new EmailDeliveryException(
                    "Email service is not configured on the server. Please contact the administrator.",
                    true
            );
        }
        if (apiUrl.isEmpty() || (!apiUrl.startsWith("https://") && !apiUrl.startsWith("http://"))) {
            log.error("Email delivery skipped: invalid email API URL configuration.");
            throw new EmailDeliveryException(
                    "Email service URL is not configured properly.",
                    true
            );
        }

        try {
            Map<String, Object> payload = Map.of(
                    "sender", Map.of(
                            "name", fromName,
                            "email", fromAddress
                    ),
                    "to", List.of(Map.of("email", toEmail)),
                    "subject", subject,
                    "textContent", textContent
            );
            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(readTimeout)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .header("api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int statusCode = response.statusCode();

            if (statusCode < 200 || statusCode >= 300) {
                String safeError = extractSafeErrorMessage(response.body());
                log.error("Email API rejected request with status {} ({})", statusCode, safeError);
                throw new EmailDeliveryException(
                        "Failed to deliver email through provider (HTTP " + statusCode + ").",
                        false
                );
            }
        } catch (EmailDeliveryException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.error("Email API request was interrupted.");
            throw new EmailDeliveryException("Email delivery was interrupted. Please try again.", false, e);
        } catch (IOException e) {
            log.error("Email API network error: {}", e.getClass().getSimpleName());
            throw new EmailDeliveryException("Unable to reach email service. Please try again later.", false, e);
        } catch (IllegalArgumentException e) {
            log.error("Invalid email API configuration: {}", e.getMessage());
            throw new EmailDeliveryException("Email service configuration is invalid.", true, e);
        }
    }

    private String extractSafeErrorMessage(String body) {
        if (body == null || body.isBlank()) {
            return "empty response";
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            String code = node.path("code").asText("");
            String message = node.path("message").asText("");
            if (!code.isEmpty() || !message.isEmpty()) {
                return code + (message.isEmpty() ? "" : ": " + message);
            }
        } catch (Exception ignored) {
            // Fall through to generic summary
        }
        return "provider error";
    }
}
