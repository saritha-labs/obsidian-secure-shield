package com.obsidiansecureshield.security;

import java.time.Duration;
import java.time.Instant;

/**
 * Fixed-window rate limiter that counts in the shared state store, so every
 * instance sees the same total for a client. The window number is part of the
 * key, so a new window starts a new counter without a reset job.
 *
 * <p>The window length comes from the old token bucket settings: capacity
 * divided by refill per second. Capacity 60 with refill 1 means 60 requests per
 * 60 seconds.</p>
 */
public class SharedRateLimiter {

    public record Decision(boolean allowed, int remaining, long retryAfterSeconds) {
    }

    private static final String PREFIX = "ratelimit:";

    private final SharedStateStore store;
    private final int limit;
    private final int windowSeconds;

    public SharedRateLimiter(SharedStateStore store, double capacity, double refillPerSecond) {
        this.store = store;
        this.limit = (int) Math.max(1, Math.floor(capacity));
        this.windowSeconds = windowSeconds(capacity, refillPerSecond);
    }

    public Decision acquire(String clientKey) {
        long epochSecond = Instant.now().getEpochSecond();
        long window = epochSecond / windowSeconds;
        String key = PREFIX + clientKey + ":" + window;
        long count = store.increment(key, Duration.ofSeconds(windowSeconds));
        int remaining = (int) Math.max(0, limit - count);
        long retryAfter = Math.max(1, windowSeconds - (epochSecond % windowSeconds));
        return new Decision(count <= limit, remaining, retryAfter);
    }

    private static int windowSeconds(double capacity, double refillPerSecond) {
        if (refillPerSecond <= 0 || capacity <= 0) {
            return 1;
        }
        return (int) Math.max(1, Math.ceil(capacity / refillPerSecond));
    }
}
