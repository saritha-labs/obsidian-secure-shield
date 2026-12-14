package com.obsidiansecureshield.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Rejects oversized bodies before they reach the application.
 */
@Component
@Order(-250)
public class RequestSizeFilter extends OncePerRequestFilter {

    private final long maxBodyBytes;

    public RequestSizeFilter(@Value("${shield.request.max-body-bytes}") long maxBodyBytes) {
        this.maxBodyBytes = maxBodyBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > maxBodyBytes) {
            FilterSupport.writeProblem(request, response, 413, "Payload Too Large",
                "Request body exceeds the " + maxBodyBytes + " byte limit");
            return;
        }
        filterChain.doFilter(request, response);
    }
}
