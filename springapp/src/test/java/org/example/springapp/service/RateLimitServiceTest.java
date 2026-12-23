package org.example.springapp.service;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitServiceTest {

    private static class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @Test
    void enforcesCooldownAndMaxRequestsPerEmail() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-23T00:00:00Z"));
        RateLimitService limiter = new RateLimitService(clock, 2, 10, 900, 60, 20, 900, 60, 60);

        assertTrue(limiter.checkSendVerification("a@example.com", "1.1.1.1").allowed());

        // Immediate retry blocked by cooldown
        var cooldownBlocked = limiter.checkSendVerification("a@example.com", "1.1.1.1");
        assertFalse(cooldownBlocked.allowed());
        assertEquals(60, cooldownBlocked.retryAfterSeconds());

        // Advance past cooldown -> 2nd send allowed
        clock.advanceSeconds(61);
        assertTrue(limiter.checkSendVerification("a@example.com", "1.1.1.1").allowed());

        // Advance past cooldown -> 3rd send blocked by max-per-email window
        clock.advanceSeconds(61);
        var windowBlocked = limiter.checkSendVerification("a@example.com", "1.1.1.1");
        assertFalse(windowBlocked.allowed());

        // Advance past full window -> allowed again
        clock.advanceSeconds(900);
        assertTrue(limiter.checkSendVerification("a@example.com", "1.1.1.1").allowed());
    }

    @Test
    void enforcesIpLimitAcrossDifferentEmails() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-23T00:00:00Z"));
        RateLimitService limiter = new RateLimitService(clock, 5, 2, 900, 0, 20, 900, 60, 60);

        assertTrue(limiter.checkSendVerification("one@example.com", "2.2.2.2").allowed());
        assertTrue(limiter.checkSendVerification("two@example.com", "2.2.2.2").allowed());
        assertFalse(limiter.checkSendVerification("three@example.com", "2.2.2.2").allowed());
    }
}
