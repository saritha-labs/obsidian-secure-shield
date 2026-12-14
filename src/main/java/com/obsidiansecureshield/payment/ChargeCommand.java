package com.obsidiansecureshield.payment;

import com.obsidiansecureshield.domain.Money;

/**
 * A charge request to the provider. It carries the provider token, never a card
 * number, and the idempotency key so a retry cannot charge twice.
 */
public record ChargeCommand(String cardToken, Money amount, String idempotencyKey, String description) {
}
