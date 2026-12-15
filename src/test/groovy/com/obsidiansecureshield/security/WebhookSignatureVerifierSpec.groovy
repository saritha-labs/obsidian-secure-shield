package com.obsidiansecureshield.security

import spock.lang.Specification

class WebhookSignatureVerifierSpec extends Specification {

    def "constructor rejects short secret"() {
        when:
        new WebhookSignatureVerifier("short", 300)
        then:
        thrown(IllegalStateException)
    }

    def "constructor rejects null secret"() {
        when:
        new WebhookSignatureVerifier(null, 300)
        then:
        thrown(IllegalStateException)
    }

    def "sign throws for a null body"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 300)
        when:
        v.sign("123", null)
        then:
        thrown(IllegalStateException)
    }

    def "verify rejects nulls"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 300)
        expect:
        !v.verify(null, "sig", "body")
        !v.verify("123", null, "body")
        !v.verify("123", "sig", null)
    }

    def "verify rejects bad timestamp"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 300)
        expect:
        !v.verify("not-a-number", "sig", "body")
    }

    def "verify rejects stale timestamp"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 1)
        def old = String.valueOf(System.currentTimeMillis() / 1000 - 1000)
        expect:
        !v.verify(old, v.sign(old, "body"), "body")
    }

    def "verify accepts valid signature"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 300)
        def ts = String.valueOf(System.currentTimeMillis().intdiv(1000))
        def sig = v.sign(ts, "body")
        expect:
        v.verify(ts, sig, "body")
        !v.verify(ts, "0".padLeft(sig.length(), "0"), "body")
    }

    def "sign returns hex"() {
        given:
        def v = new WebhookSignatureVerifier("0123456789abcdef", 300)
        expect:
        v.sign("123", "body").length() == 64
    }
}
