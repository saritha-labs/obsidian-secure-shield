package com.obsidiansecureshield.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Single-process store for development and tests. It resets on restart and is
 * not shared by several instances, so it is never the production choice.
 */
@Component
@ConditionalOnProperty(name = "shield.state.store", havingValue = "memory", matchIfMissing = true)
public class InMemorySharedStateStore implements SharedStateStore {

    private record Entry(String value, Instant expiresAt) {
    }

    private final Map<String, Entry> entries = new HashMap<>();

    @Override
    public synchronized boolean putIfAbsent(String key, String value, Duration ttl) {
        Instant now = Instant.now();
        Entry current = entries.get(key);
        if (current != null && current.expiresAt().isAfter(now)) {
            return false;
        }
        entries.put(key, new Entry(value, now.plus(ttl)));
        return true;
    }

    @Override
    public synchronized Optional<String> get(String key) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return Optional.empty();
        }
        if (!entry.expiresAt().isAfter(Instant.now())) {
            entries.remove(key);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public synchronized void put(String key, String value, Duration ttl) {
        entries.put(key, new Entry(value, Instant.now().plus(ttl)));
    }

    @Override
    public synchronized void delete(String key) {
        entries.remove(key);
    }

    @Override
    public synchronized boolean exists(String key) {
        return get(key).isPresent();
    }

    @Override
    public synchronized long increment(String key, Duration ttl) {
        Instant now = Instant.now();
        Entry current = entries.get(key);
        long next = 1;
        if (current != null && current.expiresAt().isAfter(now)) {
            try {
                next = Long.parseLong(current.value()) + 1;
            } catch (NumberFormatException ex) {
                next = 1;
            }
        }
        entries.put(key, new Entry(String.valueOf(next), now.plus(ttl)));
        return next;
    }
}
