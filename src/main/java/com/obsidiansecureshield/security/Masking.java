package com.obsidiansecureshield.security;

/**
 * Data masking helpers. PII must be redacted in API responses and logs unless
 * the caller is explicitly allowed to see it (for example a GDPR data export).
 */
public final class Masking {

    private Masking() {
    }

    public static String maskGovernmentId(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String cleaned = value.replaceAll("\\s", "");
        String tail = cleaned.length() <= 4 ? cleaned : cleaned.substring(cleaned.length() - 4);
        return "*".repeat(Math.max(0, cleaned.length() - tail.length())) + tail;
    }

    public static String maskPhone(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String tail = value.length() <= 4 ? value : value.substring(value.length() - 4);
        return "***-***-" + tail;
    }

    public static String maskEmail(String value) {
        if (value == null || !value.contains("@")) {
            return value == null ? null : "***";
        }
        int at = value.indexOf('@');
        return value.charAt(0) + "***" + value.substring(at);
    }

    public static String redactSecret(String value) {
        return value == null || value.isBlank() ? null : "***REDACTED***";
    }
}
