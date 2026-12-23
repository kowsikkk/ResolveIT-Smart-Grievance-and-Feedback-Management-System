package org.example.springapp.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * In-memory mock email client for local/dev/test verification workflows only.
 * Does NOT send real emails and does NOT bypass backend token verification.
 */
@Component
@ConditionalOnProperty(name = "app.email.provider", havingValue = "mock")
public class MockEmailClient implements TransactionalEmailClient {

    private static final Logger log = LoggerFactory.getLogger(MockEmailClient.class);
    private static final Set<String> ALLOWED_PROFILES = Set.of("local", "dev", "test");
    private static final int MAX_STORED_MESSAGES = 50;

    private final Environment environment;
    private final Deque<MockEmailRecord> sentEmails = new ArrayDeque<>();
    private volatile boolean simulateFailure = false;

    @Autowired
    public MockEmailClient(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void sendTextEmail(String toEmail, String subject, String textContent) {
        if (!isAllowedProfileActive()) {
            log.error("Refusing mock email delivery: active profiles do not include local, dev, or test.");
            throw new EmailDeliveryException(
                    "Mock email provider is only allowed in local, dev, or test profiles.",
                    true
            );
        }

        if (simulateFailure) {
            log.warn("[MOCK EMAIL] Simulated delivery failure for recipient={} subject={}", toEmail, subject);
            throw new EmailDeliveryException("Simulated mock email delivery failure.", false);
        }

        synchronized (sentEmails) {
            if (sentEmails.size() >= MAX_STORED_MESSAGES) {
                sentEmails.removeFirst();
            }
            sentEmails.addLast(new MockEmailRecord(toEmail, subject, textContent, Instant.now()));
        }

        log.info("[MOCK EMAIL - LOCAL ONLY] Captured email for recipient={} subject={}\n{}", toEmail, subject, textContent);
    }

    public List<MockEmailRecord> getSentEmails() {
        synchronized (sentEmails) {
            return new ArrayList<>(sentEmails);
        }
    }

    public void clear() {
        synchronized (sentEmails) {
            sentEmails.clear();
        }
    }

    public void setSimulateFailure(boolean simulateFailure) {
        this.simulateFailure = simulateFailure;
    }

    private boolean isAllowedProfileActive() {
        return Arrays.stream(environment.getActiveProfiles())
                .map(String::toLowerCase)
                .anyMatch(ALLOWED_PROFILES::contains);
    }

    public record MockEmailRecord(String toEmail, String subject, String textContent, Instant capturedAt) {}
}
