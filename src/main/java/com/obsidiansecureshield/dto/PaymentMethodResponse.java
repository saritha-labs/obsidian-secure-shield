package com.obsidiansecureshield.dto;

public record PaymentMethodResponse(
    String id,
    String brand,
    String last4,
    int expMonth,
    int expYear,
    boolean expired
) {
}
