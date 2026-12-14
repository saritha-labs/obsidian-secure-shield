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
        def client = WebClientUtils.getWebClientWithFilter("http://localhost:8080",
            WebClientUtils.correlationIdFilter("corr-12345678"))

        then:
        client instanceof WebClient
    }
}
