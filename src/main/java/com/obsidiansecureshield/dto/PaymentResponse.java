package com.obsidiansecureshield.dto;

public record PaymentResponse(
    String transactionId,
    String status,
    String amount,
    String currency,
    String cardLast4,
    String providerReference,
    boolean requiresAction,
    String nextActionUrl,
    String failureReason,
    String createdAt
) {
}
