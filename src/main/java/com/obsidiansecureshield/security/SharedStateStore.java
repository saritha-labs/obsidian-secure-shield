package com.obsidiansecureshield.security;

import java.time.Duration;
import java.util.Optional;

/**
 * Small key-value store for state that must be shared by every instance:
 * idempotency keys, revoked token ids and login counters. The default
 * implementation is per-process; production uses the JDBC or Redis one.
 */
public interface SharedStateStore {

    /**
     * @return true when this caller created the key, false when it already existed
     */
    boolean putIfAbsent(String key, String value, Duration ttl);

    Optional<String> get(String key);

    void put(String key, String value, Duration ttl);

    void delete(String key);

    boolean exists(String key);

    /**
     * Atomic counter with a time to live. Used for login failures.
     */
    long increment(String key, Duration ttl);
}
