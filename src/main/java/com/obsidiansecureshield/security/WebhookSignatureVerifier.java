package com.obsidiansecureshield.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Verifies provider webhooks with an HMAC-SHA256 signature over
 * {@code timestamp + "." + body}. The signature is compared in constant time,
 * and an old timestamp is rejected so a captured request cannot be replayed.
 *
 * A webhook arrives without a user token, so this signature is the only proof
 * that the event came from the provider.
 */
@Component
public class WebhookSignatureVerifier {

    private static final String ALGORITHM = "HmacSHA256";

    private final byte[] secret;
    private final long toleranceSeconds;

    public WebhookSignatureVerifier(@Value("${shield.payments.webhook-secret}") String secret,
                                    @Value("${shield.payments.webhook-tolerance-seconds:300}") long toleranceSeconds) {
        if (secret == null || secret.length() < 16) {
            throw new IllegalStateException("The webhook secret must be at least 16 characters");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.toleranceSeconds = toleranceSeconds;
    }

    public boolean verify(String timestampHeader, String signatureHeader, String body) {
        if (timestampHeader == null || signatureHeader == null || body == null) {
            return false;
        }
        long timestamp;
        try {
            timestamp = Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            return false;
        }
        long skew = Math.abs(Instant.now().getEpochSecond() - timestamp);
        if (skew > toleranceSeconds) {
            return false;
        }
        String expected = sign(timestampHeader.trim(), body);
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.US_ASCII),
            signatureHeader.trim().toLowerCase().getBytes(StandardCharsets.US_ASCII));
    }

    public String sign(String timestamp, String body) {
        try {
            java.util.Objects.requireNonNull(timestamp);
            java.util.Objects.requireNonNull(body);
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(secret, ALGORITHM));
            return HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Webhook signature could not be computed", ex);
        }
    }
}
