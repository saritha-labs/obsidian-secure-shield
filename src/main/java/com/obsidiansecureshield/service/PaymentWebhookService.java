package com.obsidiansecureshield.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.obsidiansecureshield.domain.PaymentStatus;
import com.obsidiansecureshield.domain.PaymentTransaction;
import com.obsidiansecureshield.domain.Refund;
import com.obsidiansecureshield.domain.WebhookEvent;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.repository.PaymentTransactionRepository;
import com.obsidiansecureshield.repository.RefundRepository;
import com.obsidiansecureshield.repository.WebhookEventRepository;
import com.obsidiansecureshield.security.WebhookSignatureVerifier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/**
 * Handles provider webhooks. A request is accepted only with a valid signature,
 * a fresh timestamp and an event id that has never been seen, so a replay or a
 * forged call cannot change a payment. The event row is written first; the
 * primary key on the event id is the cross-instance replay guard.
 */
@Service
@Slf4j
public class PaymentWebhookService {

    private final ObjectMapper objectMapper;
    private final WebhookSignatureVerifier signatureVerifier;
    private final WebhookEventRepository webhookEventRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final RefundRepository refundRepository;
    private final AuditService auditService;

    public PaymentWebhookService(ObjectMapper objectMapper,
                                 WebhookSignatureVerifier signatureVerifier,
                                 WebhookEventRepository webhookEventRepository,
                                 PaymentTransactionRepository paymentTransactionRepository,
                                 RefundRepository refundRepository,
                                 AuditService auditService) {
        this.objectMapper = objectMapper;
        this.signatureVerifier = signatureVerifier;
        this.webhookEventRepository = webhookEventRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.refundRepository = refundRepository;
        this.auditService = auditService;
    }

    /**
     * @return true when the event was new, false when it was a replay
     */
    public boolean handle(String timestamp, String signature, String body) {
        if (!signatureVerifier.verify(timestamp, signature, body)) {
            L.warn("Rejected a payment webhook with a bad signature or an old timestamp");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }
        JsonNode payload;
        try {
            payload = objectMapper.readTree(body);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Malformed webhook body");
        }
        String eventId = text(payload, "id");
        String type = text(payload, "type");
        if (eventId == null || type == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The webhook needs an id and a type");
        }
        if (webhookEventRepository.existsByEventId(eventId)) {
            return false;
        }
        try {
            webhookEventRepository.saveAndFlush(new WebhookEvent(eventId, type));
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
        JsonNode data = payload.path("data");
        switch (type) {
            case "payment.captured" -> onCaptured(data);
            case "payment.failed" -> onFailed(data);
            case "refund.succeeded" -> onRefundSucceeded(data);
            default -> L.info("Ignored webhook type {}", type);
        }
        auditService.record("PAYMENT_WEBHOOK", eventId + " | " + type);
        return true;
    }

    private void onCaptured(JsonNode data) {
        String reference = text(data, "reference");
        findTransaction(data).ifPresent(transaction -> {
            if (transaction.getStatus() == PaymentStatus.PENDING
                || transaction.getStatus() == PaymentStatus.REQUIRES_ACTION) {
                transaction.capture(reference == null ? "webhook_" + transaction.getId() : reference);
                paymentTransactionRepository.save(transaction);
            }
        });
    }

    private void onFailed(JsonNode data) {
        findTransaction(data).ifPresent(transaction -> {
            if (transaction.getStatus() == PaymentStatus.PENDING
                || transaction.getStatus() == PaymentStatus.REQUIRES_ACTION) {
                transaction.decline(text(data, "reason"));
                paymentTransactionRepository.save(transaction);
            }
        });
    }

    private void onRefundSucceeded(JsonNode data) {
        String reference = text(data, "reference");
        if (reference == null) {
            return;
        }
        refundRepository.findByProviderRef(reference).ifPresent(refund -> {
            if (refund.getStatus() == Refund.Status.PENDING) {
                refund.markSucceeded(reference);
                refundRepository.save(refund);
                paymentTransactionRepository.findById(refund.getTransactionId()).ifPresent(transaction -> {
                    transaction.refund(refund.getAmount());
                    paymentTransactionRepository.save(transaction);
                });
            }
        });
    }

    private Optional<PaymentTransaction> findTransaction(JsonNode data) {
        String providerReference = text(data, "reference");
        if (providerReference != null) {
            Optional<PaymentTransaction> byReference =
                paymentTransactionRepository.findByProviderRef(providerReference);
            if (byReference.isPresent()) {
                return byReference;
            }
        }
        String transactionId = text(data, "transaction_id");
        if (transactionId == null) {
            return Optional.empty();
        }
        try {
            return paymentTransactionRepository.findById(UUID.fromString(transactionId));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() || value.asText().isBlank() ? null : value.asText();
    }
}
