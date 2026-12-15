package com.obsidiansecureshield.security

import spock.lang.Specification

import java.time.Instant

class PaymentSecuritySpec extends Specification {

    private static final String SECRET = "unit-test-webhook-secret-value"

    def "a card number is rejected and a provider token is accepted"() {
        when:
        CardDataGuard.assertTokenized("4242 4242 4242 4242")

        then:
        def ex = thrown(IllegalArgumentException)
        ex.message.contains("Card numbers")

        when:
        CardDataGuard.assertTokenized("tok_visa_1234")

        then:
        noExceptionThrown()
    }

    def "Luhn detection finds real card numbers but not tokens"() {
        expect:
        CardDataGuard.looksLikeCardNumber(value) == expected

        where:
        value                   | expected
        "4242424242424242"      | true
        "4242 4242 4242 4242"   | true
        "4111111111111111"      | true
        "4242424242424241"      | false
        "5555555555554444"      | true
        "1234"                  | false
        "tok_4242424242424242"  | false
        null                    | false
    }

    def "a malformed or blank token is rejected"() {
        when:
        CardDataGuard.assertTokenized(token)

        then:
        thrown(IllegalArgumentException)

        where:
        token << [null, "", "card_123", "tok_", "tok_visa 12"]
    }

    def "the fingerprint is stable and hides the token"() {
        when:
        def first = CardDataGuard.fingerprint("tok_visa_1234")
        def second = CardDataGuard.fingerprint("tok_visa_1234")

        then:
        first == second
        first.length() == 64
        !first.contains("visa")
    }

    def "fingerprint throws for a null token"() {
        when:
        CardDataGuard.fingerprint(null)

        then:
        thrown(IllegalStateException)
    }

    def "a fresh signed webhook body passes verification"() {
        given:
        def verifier = new WebhookSignatureVerifier(SECRET, 300)
        def timestamp = String.valueOf(Instant.now().getEpochSecond())
        def body = '{"id":"evt_1","type":"payment.captured"}'

        expect:
        verifier.verify(timestamp, verifier.sign(timestamp, body), body)
        verifier.verify(timestamp, verifier.sign(timestamp, body).toUpperCase(), body)
    }

    def "a wrong signature, a missing header or an old timestamp is rejected"() {
        given:
        def verifier = new WebhookSignatureVerifier(SECRET, 300)
        def body = '{"id":"evt_2"}'
        def now = String.valueOf(Instant.now().getEpochSecond())
        def old = String.valueOf(Instant.now().minusSeconds(3600).getEpochSecond())

        expect:
        !verifier.verify(now, "deadbeef", body)
        !verifier.verify(now, null, body)
        !verifier.verify(null, verifier.sign(now, body), body)
        !verifier.verify("not-a-number", verifier.sign(now, body), body)
        !verifier.verify(old, verifier.sign(old, body), body)
        !verifier.verify(now, verifier.sign(now, body), body + " ")
    }

    def "a short webhook secret is refused at startup"() {
        when:
        new WebhookSignatureVerifier("short", 300)

        then:
        thrown(IllegalStateException)
    }
}
