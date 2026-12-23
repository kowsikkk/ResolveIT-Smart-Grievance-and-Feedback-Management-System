package org.example.springapp.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RateLimitService {

    private static final int CLEANUP_THRESHOLD = 1000;

    private final Map<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int sendMaxPerEmail;
    private final int sendMaxPerIp;
    private final long sendWindowSeconds;
    private final long sendCooldownSeconds;
    private final int verifyMaxPerIp;
    private final long verifyWindowSeconds;
    private final int statusMaxPerIp;
    private final long statusWindowSeconds;

    @Autowired
    public RateLimitService(
            @Value("${app.rate-limit.send.max-per-email:3}") int sendMaxPerEmail,
            @Value("${app.rate-limit.send.max-per-ip:10}") int sendMaxPerIp,
            @Value("${app.rate-limit.send.window-seconds:900}") long sendWindowSeconds,
            @Value("${app.rate-limit.send.cooldown-seconds:60}") long sendCooldownSeconds,
            @Value("${app.rate-limit.verify.max-per-ip:20}") int verifyMaxPerIp,
            @Value("${app.rate-limit.verify.window-seconds:900}") long verifyWindowSeconds,
            @Value("${app.rate-limit.status.max-per-ip:60}") int statusMaxPerIp,
            @Value("${app.rate-limit.status.window-seconds:60}") long statusWindowSeconds
    ) {
        this(
                Clock.systemUTC(),
                sendMaxPerEmail,
                sendMaxPerIp,
                sendWindowSeconds,
                sendCooldownSeconds,
                verifyMaxPerIp,
                verifyWindowSeconds,
                statusMaxPerIp,
                statusWindowSeconds
        );
    }

    RateLimitService(
            Clock clock,
            int sendMaxPerEmail,
            int sendMaxPerIp,
            long sendWindowSeconds,
            long sendCooldownSeconds,
            int verifyMaxPerIp,
            long verifyWindowSeconds,
            int statusMaxPerIp,
            long statusWindowSeconds
    ) {
        this.clock = clock;
        this.sendMaxPerEmail = sendMaxPerEmail;
        this.sendMaxPerIp = sendMaxPerIp;
        this.sendWindowSeconds = sendWindowSeconds;
        this.sendCooldownSeconds = sendCooldownSeconds;
        this.verifyMaxPerIp = verifyMaxPerIp;
        this.verifyWindowSeconds = verifyWindowSeconds;
        this.statusMaxPerIp = statusMaxPerIp;
        this.statusWindowSeconds = statusWindowSeconds;
    }

    public RateLimitResult checkSendVerification(String normalizedEmail, String clientIp) {
        RateLimitResult ipResult = checkAndRecord(
                "send:ip:" + safeKey(clientIp),
                sendMaxPerIp,
                Duration.ofSeconds(sendWindowSeconds),
                Duration.ZERO,
                false
        );
        if (!ipResult.allowed()) {
            return ipResult;
        }

        RateLimitResult emailResult = checkAndRecord(
                "send:email:" + safeKey(normalizedEmail),
                sendMaxPerEmail,
                Duration.ofSeconds(sendWindowSeconds),
                Duration.ofSeconds(sendCooldownSeconds),
                true
        );
        if (!emailResult.allowed()) {
            return emailResult;
        }

        record("send:ip:" + safeKey(clientIp));
        return RateLimitResult.allow();
    }

    public RateLimitResult checkVerifyEmail(String clientIp) {
        return checkAndRecord(
                "verify:ip:" + safeKey(clientIp),
                verifyMaxPerIp,
                Duration.ofSeconds(verifyWindowSeconds),
                Duration.ZERO,
                true
        );
    }

    public RateLimitResult checkVerificationStatus(String clientIp) {
        return checkAndRecord(
                "status:ip:" + safeKey(clientIp),
                statusMaxPerIp,
                Duration.ofSeconds(statusWindowSeconds),
                Duration.ZERO,
                true
        );
    }

    private RateLimitResult checkAndRecord(
            String key,
            int maxRequests,
            Duration window,
            Duration minCooldown,
            boolean recordIfAllowed
    ) {
        if (buckets.size() > CLEANUP_THRESHOLD) {
            pruneStaleEntries(Duration.ofSeconds(Math.max(sendWindowSeconds, Math.max(verifyWindowSeconds, statusWindowSeconds))));
        }

        Instant now = Instant.now(clock);
        Deque<Instant> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            evictOlderThan(deque, now.minus(window));

            if (!minCooldown.isZero() && !deque.isEmpty()) {
                Instant nextAllowed = deque.peekLast().plus(minCooldown);
                if (nextAllowed.isAfter(now)) {
                    long retryAfter = Math.max(1, (Duration.between(now, nextAllowed).toMillis() + 999) / 1000);
                    return RateLimitResult.deny(
                            retryAfter,
                            "Please wait " + retryAfter + " seconds before requesting another verification email."
                    );
                }
            }

            if (deque.size() >= maxRequests) {
                Instant nextAllowed = deque.peekFirst().plus(window);
                long retryAfter = Math.max(1, (Duration.between(now, nextAllowed).toMillis() + 999) / 1000);
                return RateLimitResult.deny(
                        retryAfter,
                        "Too many requests. Please wait " + retryAfter + " seconds before trying again."
                );
            }

            if (recordIfAllowed) {
                deque.addLast(now);
            }
            return RateLimitResult.allow();
        }
    }

    private void record(String key) {
        Instant now = Instant.now(clock);
        Deque<Instant> deque = buckets.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(now);
        }
    }

    private void evictOlderThan(Deque<Instant> deque, Instant cutoff) {
        while (!deque.isEmpty() && !deque.peekFirst().isAfter(cutoff)) {
            deque.removeFirst();
        }
    }

    private void pruneStaleEntries(Duration maxWindow) {
        Instant cutoff = Instant.now(clock).minus(maxWindow);
        Iterator<Map.Entry<String, Deque<Instant>>> iterator = buckets.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Deque<Instant>> entry = iterator.next();
            Deque<Instant> deque = entry.getValue();
            synchronized (deque) {
                evictOlderThan(deque, cutoff);
                if (deque.isEmpty()) {
                    iterator.remove();
                }
            }
        }
    }

    private String safeKey(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }

    public record RateLimitResult(boolean allowed, long retryAfterSeconds, String message) {
        public static RateLimitResult allow() {
            return new RateLimitResult(true, 0, null);
        }

        public static RateLimitResult deny(long retryAfterSeconds, String message) {
            return new RateLimitResult(false, retryAfterSeconds, message);
        }
    }
}
