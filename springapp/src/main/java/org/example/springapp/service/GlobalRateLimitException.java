package org.example.springapp.service;

public class GlobalRateLimitException extends RuntimeException {

    private final long retryAfterSeconds;

    public GlobalRateLimitException(String message, long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
