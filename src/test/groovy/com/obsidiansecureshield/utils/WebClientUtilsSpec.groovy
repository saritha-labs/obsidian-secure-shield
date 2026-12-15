package com.obsidiansecureshield.utils

import org.springframework.web.reactive.function.client.WebClient
import spock.lang.Specification

class WebClientUtilsSpec extends Specification {

    def "builds a WebClient with a base URL"() {
        when:
        def client = WebClientUtils.getWebClient("http://localhost:8080")

        then:
        client != null
    }

    def "builds a WebClient with a correlation id filter"() {
        when:
        def filter = WebClientUtils.correlationIdFilter("corr-12345678")
        def client = WebClientUtils.getWebClientWithFilter("http://localhost:8080", filter)
        def req = org.springframework.web.reactive.function.client.ClientRequest.create(org.springframework.http.HttpMethod.GET, java.net.URI.create("http://localhost:8080/x")).build()
        def captured = [null]
        def next = { cr -> captured[0] = cr; reactor.core.publisher.Mono.empty() } as org.springframework.web.reactive.function.client.ExchangeFunction
        filter.filter(req, next).block()

        then:
        client instanceof WebClient
        captured[0].headers().getFirst("X-Correlation-Id") == "corr-12345678"
    }
}
