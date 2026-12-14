package com.obsidiansecureshield.dto;

import java.util.List;

/**
 * Result of comparing the payment ledger with the provider settlement report.
 * Any non-empty difference list needs a human check.
 */
public record ReconciliationResponse(
    String from,
    String to,
    int ledgerCount,
    int providerCount,
    List<String> matchedReferences,
    List<String> missingAtProvider,
    List<String> missingInLedger,
    String ledgerTotal,
    String providerTotal,
    boolean balanced
) {
}
