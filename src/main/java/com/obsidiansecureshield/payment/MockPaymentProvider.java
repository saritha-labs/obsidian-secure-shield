package com.obsidiansecureshield.payment;

import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.exception.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local stand-in for a card provider. It follows the same contract as a real
 * provider so the rest of the code, its tests and the demo need no network.
 *
 * Rules used by the demos and tests:
 * - a token that contains "declined" is declined,
 * - a token that contains "broken" simulates a provider outage,
 * - a charge above the SCA threshold needs a 3-D Secure challenge,
 * - a challenge token that contains "denied" fails the challenge.
 */
@Component
@ConditionalOnProperty(name = "shield.payments.provider", havingValue = "mock", matchIfMissing = true)
@Slf4j
public class MockPaymentProvider implements PaymentProvider {

    private static final int MAX_CAPTURED_TOKENS = 10_000;

    private final BigDecimal scaThreshold;
    private final Map<String, ChargeCommand> pending = new ConcurrentHashMap<>();
    private final Map<String, SettlementRecord> settlements = new ConcurrentHashMap<>();
    private final Map<String, BigDecimal> refunded = new ConcurrentHashMap<>();

    public MockPaymentProvider(@Value("${shield.payments.sca-threshold:50.00}") BigDecimal scaThreshold) {
        this.scaThreshold = scaThreshold;
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public ProviderResult authorize(ChargeCommand command) {
        String token = command.cardToken().toLowerCase(Locale.ROOT);
        if (token.contains("broken")) {
            throw new IllegalStateException("Provider unavailable");
        }
        if (token.contains("declined")) {
            return new ProviderResult(null, ProviderStatus.DECLINED, null, "insufficient_funds");
        }
        String reference = "ch_" + UUID.randomUUID().toString().replace("-", "");
        if (command.amount().amount().compareTo(scaThreshold) > 0) {
            pending.put(reference, command);
            return new ProviderResult(reference, ProviderStatus.REQUIRES_ACTION,
                "https://3ds.payments.test/challenge/" + reference, null);
        }
        settle(reference, command.amount());
        return ProviderResult.captured(reference);
    }

    @Override
    public ProviderResult capture(String reference, String challengeToken) {
        ChargeCommand command = pending.get(reference);
        if (command == null) {
            return ProviderResult.failed("unknown_authorization");
        }
        if (challengeToken == null || challengeToken.isBlank()) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "The 3-D Secure challenge token is required");
        }
        if (challengeToken.toLowerCase(Locale.ROOT).contains("denied")) {
            return new ProviderResult(reference, ProviderStatus.DECLINED, null, "sca_failed");
        }
        pending.remove(reference);
        settle(reference, command.amount());
        return ProviderResult.captured(reference);
    }

    @Override
    public ProviderResult refund(String reference, Money amount) {
        SettlementRecord settlement = settlements.get(reference);
        if (settlement == null) {
            return ProviderResult.failed("unknown_charge");
        }
        BigDecimal alreadyRefunded = refunded.getOrDefault(reference, BigDecimal.ZERO);
        BigDecimal total = alreadyRefunded.add(amount.amount());
        if (total.compareTo(settlement.amount().amount()) > 0) {
            return ProviderResult.failed("refund_exceeds_capture");
        }
        refunded.put(reference, total);
        return new ProviderResult("re_" + UUID.randomUUID().toString().replace("-", ""),
            ProviderStatus.REFUNDED, null, null);
    }

    @Override
    public List<SettlementRecord> settlements(Instant from, Instant to) {
        return settlements.values().stream()
            .filter(record -> !record.settledAt().isBefore(from) && !record.settledAt().isAfter(to))
            .toList();
    }

    private void settle(String reference, Money amount) {
        if (settlements.size() >= MAX_CAPTURED_TOKENS) {
            settlements.clear();
        }
        settlements.put(reference, new SettlementRecord(reference, amount, Instant.now()));
    }
}
