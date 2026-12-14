package com.obsidiansecureshield.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Idempotency keys for POST endpoints. A duplicate key inside the TTL window is
 * rejected with 409 so a network retry cannot create a second payment or loan.
 * The claim is atomic in the shared store, so it holds across instances. Card
 * payments use their own durable ledger key and are skipped here.
 */
@Component
@Order(-150)
public class IdempotencyFilter extends OncePerRequestFilter {

    private static final String HEADER = "Idempotency-Key";
    private final SharedStateStore stateStore;
    private final Duration ttl;

    public IdempotencyFilter(long ttlMinutes) {
        this(ttlMinutes, new InMemorySharedStateStore());
    }

    @Autowired
    public IdempotencyFilter(@Value("${shield.idempotency.ttl-minutes}") long ttlMinutes,
                             SharedStateStore stateStore) {
        this.ttl = Duration.ofMinutes(ttlMinutes);
        this.stateStore = stateStore;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equalsIgnoreCase(request.getMethod())
            || !request.getRequestURI().startsWith("/api/")
            || request.getHeader(HEADER) == null
            || request.getRequestURI().startsWith("/api/v1/payments");
    }

    // Payments use a durable, database-backed idempotency key that also replays
    // the first response, so this in-memory filter must not block the retry.

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank() || key.length() > 100) {
            FilterSupport.writeProblem(request, response, 400, "Bad Request",
                "Idempotency-Key must be 1-100 characters");
            return;
        }
        String scopedKey = request.getRequestURI() + "|" + FilterSupport.clientKey(request) + "|" + key;
        if (!stateStore.putIfAbsent(scopedKey, "1", ttl)) {
            FilterSupport.writeProblem(request, response, 409, "Duplicate Request",
                "This Idempotency-Key was already used for this endpoint");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
