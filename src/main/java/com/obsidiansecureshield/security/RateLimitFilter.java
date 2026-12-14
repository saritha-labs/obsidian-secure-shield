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

/**
 * Per-client rate limit on every API route (API key when present, else client
 * IP). The counter lives in the shared state store, so the limit holds when
 * several instances run behind a load balancer. Returns 429 with Retry-After,
 * and rate-limit headers on every response.
 */
@Component
@Order(-200)
public class RateLimitFilter extends OncePerRequestFilter {

    private final SharedRateLimiter limiter;

    @Autowired
    public RateLimitFilter(SharedStateStore store,
                           @Value("${shield.rate-limit.capacity}") double capacity,
                           @Value("${shield.rate-limit.refill-per-second}") double refillPerSecond) {
        this(new SharedRateLimiter(store, capacity, refillPerSecond));
    }

    RateLimitFilter(double capacity, double refillPerSecond) {
        this(new SharedRateLimiter(new InMemorySharedStateStore(), capacity, refillPerSecond));
    }

    private RateLimitFilter(SharedRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String key = FilterSupport.clientKey(request);
        SharedRateLimiter.Decision decision = limiter.acquire(key);
        response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
        if (!decision.allowed()) {
            response.setHeader("Retry-After", String.valueOf(decision.retryAfterSeconds()));
            FilterSupport.writeProblem(request, response, 429, "Too Many Requests",
                "Rate limit exceeded. Slow down and retry.");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
