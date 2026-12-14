package com.obsidiansecureshield.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * API key authentication for service-to-service calls. Keys are supplied from
 * configuration/secrets manager and compared in constant time. An API key only
 * grants the SERVICE role; it cannot act as a human user.
 */
@Component
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private final Map<String, String> keyToClient = new HashMap<>();

    public ApiKeyAuthenticationFilter(@Value("${shield.api-keys}") String apiKeys) {
        for (String entry : apiKeys.split(",")) {
            String[] parts = entry.split(":", 2);
            if (parts.length == 2 && !parts[0].isBlank()) {
                keyToClient.put(parts[0].trim(), parts[1].trim());
            }
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String presentedKey = request.getHeader("X-API-Key");
        if (presentedKey == null || presentedKey.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        String client = constantTimeLookup(presentedKey);
        if (client == null) {
            FilterSupport.writeProblem(request, response, 401, "Unauthorized", "Invalid API key");
            return;
        }
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
            "service:" + client, null, List.of(new SimpleGrantedAuthority("ROLE_SERVICE")));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }

    private String constantTimeLookup(String presentedKey) {
        byte[] presented = presentedKey.getBytes(StandardCharsets.UTF_8);
        String match = null;
        for (Map.Entry<String, String> entry : keyToClient.entrySet()) {
            boolean equal = MessageDigest.isEqual(presented, entry.getKey().getBytes(StandardCharsets.UTF_8));
            if (equal) {
                match = entry.getValue();
            }
        }
        return match;
    }
}
