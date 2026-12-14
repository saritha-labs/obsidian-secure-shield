package com.obsidiansecureshield.domain;

/**
 * Input sanitization at the domain boundary.
 * XSS-safe text is produced by rejecting markup, and phone numbers are normalized
 * to E.164 before they are persisted.
 */
public final class InputSanitizer {

    private InputSanitizer() {
    }

    public static String safeText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.contains("<") || trimmed.contains(">")) {
            throw new IllegalArgumentException("Input must not contain HTML markup");
        }
        return trimmed.replaceAll("[\\p{Cntrl}&&[^\n\t]]", "");
    }

    public static String normalizePhone(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String digits = value.replaceAll("[^0-9+]", "");
        if (digits.startsWith("00")) {
            digits = "+" + digits.substring(2);
        }
        if (digits.startsWith("+")) {
            String body = digits.substring(1);
            if (body.length() < 8 || body.length() > 15) {
                throw new IllegalArgumentException("Phone number must have 8-15 digits in E.164 form");
            }
            return "+" + body;
        }
        if (digits.length() == 10) {
            return "+1" + digits;
        }
        throw new IllegalArgumentException("Phone number must be in E.164 form or a 10 digit local number");
    }
}
