package com.obsidiansecureshield.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * API versioning and deprecation signalling. v1 is still served but marked
 * deprecated with a Sunset date; clients should move to /api/v2.
 */
@Component
@Order(-140)
public class ApiVersionHeaderFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String uri = request.getRequestURI();
        if (uri.startsWith("/api/v1/")) {
            response.setHeader("Deprecation", "true");
            response.setHeader("Sunset", "Wed, 31 Dec 2026 23:59:59 GMT");
            response.setHeader("X-API-Version", "1");
            response.setHeader("Link", "</api/v2>; rel=\"successor-version\"");
        } else if (uri.startsWith("/api/v2/")) {
            response.setHeader("X-API-Version", "2");
        }
        filterChain.doFilter(request, response);
    }
}
