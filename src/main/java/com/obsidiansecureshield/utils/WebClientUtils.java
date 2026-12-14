package com.obsidiansecureshield.utils;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

public final class WebClientUtils {

    private WebClientUtils() {
    }

    public static WebClient getWebClient(String baseUrl) {
        return WebClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    public static WebClient getWebClientWithFilter(String baseUrl, ExchangeFilterFunction filter) {
        return WebClient.builder()
            .baseUrl(baseUrl)
            .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .filter(filter)
            .build();
    }

    /**
     * Adds the correlation id to every outbound call so downstream services can
     * join their logs to ours without trusting the caller.
     */
    public static ExchangeFilterFunction correlationIdFilter(String correlationId) {
        return ExchangeFilterFunction.ofRequestProcessor(clientRequest -> Mono.just(
            org.springframework.web.reactive.function.client.ClientRequest.from(clientRequest)
                .header("X-Correlation-Id", correlationId)
                .build()));
    }
}
