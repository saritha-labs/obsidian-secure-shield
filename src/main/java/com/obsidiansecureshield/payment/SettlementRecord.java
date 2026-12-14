package com.obsidiansecureshield.payment;

import com.obsidiansecureshield.domain.Money;

import java.time.Instant;

/**
 * One settled capture as reported by the provider. Reconciliation compares this
 * list with the local ledger.
 */
public record SettlementRecord(String reference, Money amount, Instant settledAt) {
}
