package com.example.E_commerce.ratelimit;

import java.util.function.LongSupplier;

/**
 * Token bucket for one identity/rule pair. Tokens refill lazily from elapsed
 * time, so no scheduled task is needed. All state changes are synchronized so
 * concurrent requests cannot double-spend a token.
 */
final class TokenBucket {

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    private final double capacity;
    private final double tokensPerSecond;
    private final LongSupplier nanoClock;

    private double availableTokens;
    private long lastRefillNanos;

    TokenBucket(double capacity, double tokensPerSecond, LongSupplier nanoClock) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        if (tokensPerSecond <= 0) {
            throw new IllegalArgumentException("tokensPerSecond must be positive");
        }

        this.capacity = capacity;
        this.tokensPerSecond = tokensPerSecond;
        this.nanoClock = nanoClock;
        this.availableTokens = capacity;
        this.lastRefillNanos = nanoClock.getAsLong();
    }

    synchronized RateLimitDecision tryConsume() {
        refill(nanoClock.getAsLong());

        if (availableTokens >= 1.0) {
            availableTokens -= 1.0;
            return RateLimitDecision.allow();
        }

        double secondsUntilToken = (1.0 - availableTokens) / tokensPerSecond;
        return RateLimitDecision.reject((long) Math.ceil(secondsUntilToken));
    }

    synchronized boolean isFullAt(long nowNanos) {
        refill(nowNanos);
        return availableTokens >= capacity;
    }

    private void refill(long nowNanos) {
        long elapsedNanos = nowNanos - lastRefillNanos;

        if (elapsedNanos > 0) {
            availableTokens = Math.min(
                    capacity,
                    availableTokens + elapsedNanos * tokensPerSecond / NANOS_PER_SECOND);
            lastRefillNanos = nowNanos;
        }
    }
}
