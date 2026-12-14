package com.obsidiansecureshield.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Pattern;

/**
 * Guard that keeps card data out of this service. Only a provider token is
 * accepted; a value that looks like a card number (13-19 digits and a valid
 * Luhn check digit) is rejected before it can reach the database or a log line.
 */
public final class CardDataGuard {

    private static final Pattern PROVIDER_TOKEN = Pattern.compile("^tok_[A-Za-z0-9_\\-]{4,116}$");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]{13,19}$");

    private CardDataGuard() {
    }

    public static void assertTokenized(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("A provider token is required");
        }
        if (looksLikeCardNumber(token)) {
            throw new IllegalArgumentException("Card numbers are not accepted. Use the provider token");
        }
        if (!PROVIDER_TOKEN.matcher(token).matches()) {
            throw new IllegalArgumentException("The provider token has an invalid format");
        }
    }

    /**
     * @return true when the value is a 13-19 digit number with a valid Luhn digit
     */
    public static boolean looksLikeCardNumber(String value) {
        if (value == null) {
            return false;
        }
        String digits = value.replaceAll("[ -]", "");
        if (!DIGITS.matcher(digits).matches()) {
            return false;
        }
        int sum = 0;
        boolean doubleDigit = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubleDigit) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleDigit = !doubleDigit;
        }
        return sum % 10 == 0;
    }

    /**
     * Stable, non-reversible reference for a token, so a duplicate token can be
     * detected without storing the token in a queryable column.
     */
    public static String fingerprint(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
