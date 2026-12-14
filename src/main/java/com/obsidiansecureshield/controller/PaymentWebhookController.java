package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.service.PaymentWebhookService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Provider webhook endpoint. It is public because the provider has no user
 * token; the HMAC signature header is the authentication. The raw body is read
 * directly because the signature is computed over the exact bytes sent.
 */
@RestController
@RequestMapping("/api/v1/payments")
public class PaymentWebhookController {

    private final PaymentWebhookService paymentWebhookService;

    public PaymentWebhookController(PaymentWebhookService paymentWebhookService) {
        this.paymentWebhookService = paymentWebhookService;
    }

    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> handle(
        @RequestHeader(value = "X-Payment-Timestamp", required = false) String timestamp,
        @RequestHeader(value = "X-Payment-Signature", required = false) String signature,
        HttpServletRequest request) throws IOException {
        String body = new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        boolean fresh = paymentWebhookService.handle(timestamp, signature, body);
        return ResponseEntity.ok(Map.of("received", true, "duplicate", !fresh));
    }
}
