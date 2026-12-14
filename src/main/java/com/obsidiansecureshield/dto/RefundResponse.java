package com.obsidiansecureshield.dto;

public record RefundResponse(
    String refundId,
    String transactionId,
    String status,
    String amount,
    String currency,
    String providerReference,
    String createdAt
) {
}
