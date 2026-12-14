package com.obsidiansecureshield.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.time.Instant;

final class FilterSupport {

    private FilterSupport() {
    }

    static void writeProblem(HttpServletRequest request, HttpServletResponse response,
                             int status, String title, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        String correlationId = response.getHeader(CorrelationIdFilter.HEADER);
        String traceId = MDC.get("traceId");
        String body = """
            {"type":"about:blank","title":"%s","status":%d,"detail":"%s","path":"%s",\
            "correlationId":"%s","traceId":"%s","timestamp":"%s"}
            """.formatted(escape(title), status, escape(detail),
            escape(request.getRequestURI()),
            escape(correlationId == null ? "" : correlationId),
            escape(traceId == null ? "" : traceId),
            Instant.now());
        response.getWriter().write(body);
    }

    static String clientKey(HttpServletRequest request) {
        String apiKey = request.getHeader("X-API-Key");
        if (apiKey != null && !apiKey.isBlank()) {
            return "api-key:" + Integer.toHexString(apiKey.hashCode());
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", " ").replace("\r", " ");
    }
}
