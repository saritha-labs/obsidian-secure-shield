package com.obsidiansecureshield.payment;

import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.utils.WebClientUtils;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Real provider adapter. Set shield.payments.provider=http and supply the base
 * URL and API key. The provider key stays in the environment or a secret store.
 * Every money call has a timeout, a retry for a dropped connection and a circuit
 * breaker, so a failing provider cannot exhaust the thread pool.
 */
@Component
@ConditionalOnProperty(name = "shield.payments.provider", havingValue = "http")
@Slf4j
public class HttpPaymentProvider implements PaymentProvider {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final WebClient webClient;

    public HttpPaymentProvider(@Value("${shield.payments.base-url}") String baseUrl,
                               @Value("${shield.payments.api-key}") String apiKey) {
        this(WebClientUtils.getWebClient(baseUrl)
            .mutate()
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
            .build());
    }

    HttpPaymentProvider(WebClient webClient) {
        this.webClient = webClient;
    }

    @Override
    public String name() {
        return "http";
    }

    @Override
    @CircuitBreaker(name = "paymentProvider", fallbackMethod = "authorizeFallback")
    @Retry(name = "paymentProvider")
    public ProviderResult authorize(ChargeCommand command) {
        try {
            Map<?, ?> response = webClient.post()
                .uri("/v1/charges")
                .header("Idempotency-Key", command.idempotencyKey())
                .bodyValue(Map.of(
                    "token", command.cardToken(),
                    "amount", command.amount().amount().toPlainString(),
                    "currency", command.amount().currency(),
                    "description", command.description() == null ? "" : command.description()))
                .retrieve()
                .bodyToMono(Map.class)
                .block(TIMEOUT);
            return toResult(response, ProviderStatus.CAPTURED);
        } catch (WebClientResponseException ex) {
            L.warn("Provider rejected the charge with status {}", ex.getStatusCode().value());
            return ProviderResult.failed("provider_error");
        }
    }

    @Override
    @CircuitBreaker(name = "paymentProvider", fallbackMethod = "captureFallback")
    @Retry(name = "paymentProvider")
    public ProviderResult capture(String reference, String challengeToken) {
        try {
            Map<?, ?> response = webClient.post()
                .uri("/v1/charges/{reference}/capture", reference)
                .bodyValue(Map.of("challenge_token", challengeToken))
                .retrieve()
                .bodyToMono(Map.class)
                .block(TIMEOUT);
            return toResult(response, ProviderStatus.CAPTURED);
        } catch (WebClientResponseException ex) {
            return ProviderResult.failed("provider_error");
        }
    }

    @Override
    @CircuitBreaker(name = "paymentProvider", fallbackMethod = "refundFallback")
    @Retry(name = "paymentProvider")
    public ProviderResult refund(String reference, Money amount) {
        try {
            Map<?, ?> response = webClient.post()
                .uri("/v1/charges/{reference}/refunds", reference)
                .bodyValue(Map.of("amount", amount.amount().toPlainString(), "currency", amount.currency()))
                .retrieve()
                .bodyToMono(Map.class)
                .block(TIMEOUT);
            return toResult(response, ProviderStatus.REFUNDED);
        } catch (WebClientResponseException ex) {
            return ProviderResult.failed("provider_error");
        }
    }

    @Override
    public List<SettlementRecord> settlements(Instant from, Instant to) {
        List<?> response = webClient.get()
            .uri("/v1/settlements?from={from}&to={to}", from.toString(), to.toString())
            .retrieve()
            .bodyToMono(List.class)
            .block(TIMEOUT);
        if (response == null) {
            return List.of();
        }
        return response.stream()
            .filter(Map.class::isInstance)
            .map(Map.class::cast)
            .map(row -> new SettlementRecord(
                String.valueOf(row.get("reference")),
                Money.of(new BigDecimal(String.valueOf(row.get("amount"))),
                    String.valueOf(row.get("currency"))),
                Instant.parse(String.valueOf(row.get("settled_at")))))
            .toList();
    }

    private ProviderResult authorizeFallback(ChargeCommand command, Exception ex) {
        L.warn("Payment provider authorize failed: {}", ex.getClass().getSimpleName());
        return ProviderResult.failed("provider_unavailable");
    }

    private ProviderResult captureFallback(String reference, String challengeToken, Exception ex) {
        L.warn("Payment provider capture failed: {}", ex.getClass().getSimpleName());
        return ProviderResult.failed("provider_unavailable");
    }

    private ProviderResult refundFallback(String reference, Money amount, Exception ex) {
        L.warn("Payment provider refund failed: {}", ex.getClass().getSimpleName());
        return ProviderResult.failed("provider_unavailable");
    }

    private ProviderResult toResult(Map<?, ?> response, ProviderStatus fallback) {
        if (response == null) {
            return ProviderResult.failed("empty_provider_response");
        }
        Object rawStatus = response.get("status");
        String status = rawStatus == null ? fallback.name() : String.valueOf(rawStatus).toUpperCase();
        String reference = response.get("reference") == null ? null : String.valueOf(response.get("reference"));
        String nextAction = response.get("next_action_url") == null
            ? null : String.valueOf(response.get("next_action_url"));
        String declineCode = response.get("decline_code") == null
            ? null : String.valueOf(response.get("decline_code"));
        return new ProviderResult(reference, ProviderStatus.valueOf(status), nextAction, declineCode);
    }
}
