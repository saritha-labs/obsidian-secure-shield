package com.obsidiansecureshield.payment;

import com.obsidiansecureshield.domain.Money;

import java.time.Instant;
import java.util.List;

/**
 * Payment provider boundary. The service never talks to a card network itself:
 * the provider holds the card data and settles the money.
 */
public interface PaymentProvider {

    String name();

    ProviderResult authorize(ChargeCommand command);

    ProviderResult capture(String reference, String challengeToken);

    ProviderResult refund(String reference, Money amount);

    List<SettlementRecord> settlements(Instant from, Instant to);
}
