package com.obsidiansecureshield.security

import spock.lang.Specification

class TotpAndRateLimiterSpec extends Specification {

    private final TotpService totpService = new TotpService()

    def "TOTP round trip works and wrong codes are rejected"() {
        given:
        def secret = totpService.generateSecret()
        def code = totpService.currentCode(secret)

        expect:
        code ==~ /\d{6}/
        totpService.verify(secret, code)
        !totpService.verify(secret, "000000")
        !totpService.verify(secret, "not-a-code")
        totpService.otpauthUri("issuer", "alice", secret).contains("secret=" + secret)
    }

    def "the limit is per client and stops the request over the limit"() {
        given:
        def limiter = new SharedRateLimiter(new InMemorySharedStateStore(), 3, 0)

        expect:
        limiter.acquire("client").allowed()
        limiter.acquire("client").allowed()
        limiter.acquire("client").allowed()
        !limiter.acquire("client").allowed()
        limiter.acquire("other-client").allowed()
    }

    def "two instances count the same client in one shared store"() {
        given:
        def store = new InMemorySharedStateStore()
        def instanceA = new SharedRateLimiter(store, 2, 0)
        def instanceB = new SharedRateLimiter(store, 2, 0)

        expect:
        instanceA.acquire("client").allowed()
        instanceB.acquire("client").allowed()
        !instanceA.acquire("client").allowed()
        !instanceB.acquire("client").allowed()
    }

    def "the last allowed request reports zero remaining and a retry delay"() {
        given:
        def limiter = new SharedRateLimiter(new InMemorySharedStateStore(), 1, 1)

        when:
        def first = limiter.acquire("client")
        def second = limiter.acquire("client")

        then:
        first.allowed()
        first.remaining() == 0
        !second.allowed()
        second.retryAfterSeconds() >= 1
    }

    def "a limiter with zero capacity uses a one second window"() {
        given:
        def limiter = new SharedRateLimiter(new InMemorySharedStateStore(), 0, 1)

        expect:
        limiter.acquire("client").retryAfterSeconds() >= 1
    }
}
