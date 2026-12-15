package com.obsidiansecureshield.security

import spock.lang.Specification

class MaskingSpec extends Specification {

    def "government id keeps only the last four characters"() {
        expect:
        Masking.maskGovernmentId("AB1234567") == "*****4567"
        Masking.maskGovernmentId(null) == null
        Masking.maskGovernmentId("  ") == null
        Masking.maskGovernmentId("abc") == "abc"
        Masking.maskGovernmentId("abcd") == "abcd"
    }

    def "phone numbers keep only the last four digits"() {
        expect:
        Masking.maskPhone("+15550101234") == "***-***-1234"
        Masking.maskPhone(null) == null
        Masking.maskPhone("  ") == null
        Masking.maskPhone("ab") == "***-***-ab"
    }

    def "email keeps the first letter and the domain"() {
        expect:
        Masking.maskEmail("alice@example.com") == "a***@example.com"
        Masking.maskEmail("not-an-email") == "***"
        Masking.maskEmail(null) == null
    }

    def "secrets are always redacted"() {
        expect:
        Masking.redactSecret("super-secret") == "***REDACTED***"
        Masking.redactSecret("") == null
        Masking.redactSecret(null) == null
        Masking.redactSecret("   ") == null
    }
}
