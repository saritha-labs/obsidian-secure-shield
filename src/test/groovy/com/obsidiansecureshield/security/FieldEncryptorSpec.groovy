package com.obsidiansecureshield.security

import java.lang.reflect.Field
import java.util.Base64
import java.util.Random
import spock.lang.Specification

class FieldEncryptorSpec extends Specification {

    def cleanup() {
        FieldEncryptor.setKey(makeKey())
    }

    static String makeKey() {
        byte[] b = new byte[32]
        new Random().nextBytes(b)
        return Base64.getEncoder().encodeToString(b)
    }

    private void setKeyNull() {
        Field f = FieldEncryptor.class.getDeclaredField("key")
        f.setAccessible(true)
        f.set(null, null)
    }

    def "setKey rejects short key"() {
        given:
        def shortKey = Base64.getEncoder().encodeToString(new byte[16])
        when:
        FieldEncryptor.setKey(shortKey)
        then:
        thrown(IllegalStateException)
    }

    def "isConfigured false and requireKey throws when no key"() {
        given:
        setKeyNull()
        expect:
        !FieldEncryptor.isConfigured()
        when:
        FieldEncryptor.encrypt("x")
        then:
        thrown(IllegalStateException)
    }

    def "encrypt and decrypt round trip"() {
        given:
        FieldEncryptor.setKey(makeKey())
        when:
        def ct = FieldEncryptor.encrypt("hello")
        then:
        ct.startsWith("ENC:")
        FieldEncryptor.decrypt(ct) == "hello"
        FieldEncryptor.isConfigured()
    }

    def "encrypt null returns null"() {
        given:
        FieldEncryptor.setKey(makeKey())
        expect:
        FieldEncryptor.encrypt(null) == null
    }

    def "encrypt already prefixed returns as is"() {
        given:
        FieldEncryptor.setKey(makeKey())
        when:
        def v = "ENC:foo:bar"
        then:
        FieldEncryptor.encrypt(v) == v
    }

    def "decrypt non-prefixed returns as is"() {
        given:
        FieldEncryptor.setKey(makeKey())
        expect:
        FieldEncryptor.decrypt("plain") == "plain"
        FieldEncryptor.decrypt(null) == null
    }

    def "decrypt failure throws"() {
        given:
        FieldEncryptor.setKey(makeKey())
        when:
        FieldEncryptor.decrypt("ENC:AAAA:BBBB")
        then:
        thrown(IllegalStateException)
    }

    def "encrypt failure throws when the key is unusable"() {
        given:
        def field = FieldEncryptor.class.getDeclaredField("key")
        field.setAccessible(true)
        field.set(null, new javax.crypto.spec.SecretKeySpec(new byte[32], "RSA"))
        when:
        FieldEncryptor.encrypt("hello")
        then:
        thrown(IllegalStateException)
    }

    def "fingerprint-style bad key is handled"() {
        given:
        def field = FieldEncryptor.class.getDeclaredField("key")
        field.setAccessible(true)
        field.set(null, null)
        expect:
        !FieldEncryptor.isConfigured()
    }
}
