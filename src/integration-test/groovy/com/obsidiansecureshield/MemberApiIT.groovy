package com.obsidiansecureshield

import static org.springframework.http.HttpHeaders.AUTHORIZATION

/**
 * Transport-level smoke test through WebTestClient (reactive HTTP client) that
 * proves the whole filter chain, JSON contract and masking work over a real
 * servlet container.
 */
class MemberApiIT extends AbstractIT {

    def "GET /api/v1/members/me returns the masked profile over HTTP"() {
        when:
        def result = webTestClient.get()
            .uri("/api/v1/members/me")
            .header(AUTHORIZATION, bearer("alice", "MEMBER"))
            .exchange()

        then:
        result.expectStatus().isOk()
        result.expectHeader().exists("X-Correlation-Id")
        result.expectBody()
            .jsonPath('$.username').isEqualTo("alice")
            .jsonPath('$.maskedGovernmentId').value({ it.endsWith("4567") })
            .jsonPath('$.passwordHash').doesNotExist()
    }

    def "service ping accepts an API key and rejects an anonymous call"() {
        when:
        def withKey = webTestClient.get()
            .uri("/api/v1/service/ping")
            .header("X-API-Key", "svc_2d4ba4ff9593463214d7d57e22bfe3a5")
            .exchange()

        then:
        withKey.expectStatus().isOk()
        withKey.expectBody().jsonPath('$.status').isEqualTo("ok")

        when:
        def anonymous = webTestClient.get().uri("/api/v1/service/ping").exchange()

        then:
        anonymous.expectStatus().isUnauthorized()
    }
}
