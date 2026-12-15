package com.obsidiansecureshield.security

import spock.lang.Specification

class TotpServiceSpec extends Specification {

    def "generateSecret returns base32"() {
        when:
        def s = new TotpService().generateSecret()
        then:
        s != null && s.length() > 0
        s == s.toUpperCase()
    }

    def "otpauthUri contains secret"() {
        when:
        def uri = new TotpService().otpauthUri("Issuer", "alice", "SECRET")
        then:
        uri.contains("secret=SECRET")
        uri.contains("issuer=Issuer")
    }

    def "verify rejects null and bad code"() {
        given:
        def t = new TotpService()
        def secret = t.generateSecret()
        expect:
        !t.verify(null, "123456")
        !t.verify(secret, null)
        !t.verify(secret, "abc")
        !t.verify(secret, "12")
    }

    def "verify accepts current code"() {
        given:
        def t = new TotpService()
        def secret = t.generateSecret()
        def code = t.currentCode(secret)
        expect:
        t.verify(secret, code)
    }

    def "currentCode returns six digits"() {
        expect:
        new TotpService().currentCode(new TotpService().generateSecret()) =~ /^\d{6}$/
    }

    def "currentCode throws for an invalid secret"() {
        when:
        new TotpService().currentCode("!!!")
        then:
        thrown(IllegalStateException)
    }

}
