package com.obsidiansecureshield.security

import com.obsidiansecureshield.exception.ApiException
import org.springframework.http.HttpStatus
import org.springframework.security.core.context.SecurityContextHolder
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Unit tests for the identity building blocks: login throttling, JWT issuing and
 * revocation, field encryption and Base32 encoding.
 */
class IdentityLayerSpec extends Specification {

    private static final String SECRET_B64 = Base64.encoder.encodeToString(new byte[32])
    private static final String PII_KEY_B64 = Base64.encoder.encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8))

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    def "login attempts lock the account after the threshold"() {
        given:
        def service = new LoginAttemptService(3, 1)

        expect:
        service.remainingAttempts("alice") == 3
        !service.recordFailure("alice")
        !service.recordFailure("alice")
        service.recordFailure("alice")
        service.remainingAttempts("alice") == 0

        when:
        service.rejectIfLocked("alice")

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.LOCKED
    }

    def "a successful login resets the failure counter"() {
        given:
        def service = new LoginAttemptService(3, 1)
        service.recordFailure("alice")

        when:
        service.reset("alice")

        then:
        service.remainingAttempts("alice") == 3
        notThrown(ApiException)
        service.rejectIfLocked("alice")
    }

    def "remainingAttempts falls back to max when stored value is corrupt"() {
        given:
        def store = new InMemorySharedStateStore()
        store.put("login:fail:alice", "not-a-number", java.time.Duration.ofHours(24))
        def service = new LoginAttemptService(store, 3, 1)

        expect:
        service.remainingAttempts("alice") == 3
    }

    def "token service issues access and refresh tokens with different types"() {
        given:
        def service = new TokenService(SECRET_B64, "PT15M", "P7D")

        when:
        def tokens = service.issue("alice", ["MEMBER"])

        then:
        tokens.tokenType() == "Bearer"
        tokens.expiresInSeconds() == 900
        tokens.accessToken() != tokens.refreshToken()

        when:
        def refresh = service.decodeRefreshToken(tokens.refreshToken())

        then:
        refresh.subject == "alice"
        refresh.getClaimAsString("typ") == TokenService.TYPE_REFRESH
    }

    def "access token cannot be used as a refresh token"() {
        given:
        def service = new TokenService(SECRET_B64, "PT15M", "P7D")
        def tokens = service.issue("alice", ["MEMBER"])

        when:
        service.decodeRefreshToken(tokens.accessToken())

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
    }

    def "a revoked refresh token is rejected"() {
        given:
        def service = new TokenService(SECRET_B64, "PT15M", "P7D")
        def tokens = service.issue("alice", ["MEMBER"])
        def jwt = service.decodeRefreshToken(tokens.refreshToken())

        when:
        service.revoke(jwt.id)
        service.decodeRefreshToken(tokens.refreshToken())

        then:
        thrown(ApiException)
    }

    def "revoke ignores a null token id"() {
        given:
        def service = new TokenService(SECRET_B64, "PT15M", "P7D")
        when:
        service.revoke(null)
        then:
        notThrown(Exception)
    }

    def "the decoder validates a non-revoked access token"() {
        given:
        def service = new TokenService(SECRET_B64, "PT15M", "P7D")
        def tokens = service.issue("alice", ["MEMBER"])
        when:
        def jwt = service.decoder().decode(tokens.accessToken())
        then:
        jwt.subject == "alice"
    }

    def "a short JWT secret is refused at startup"() {
        when:
        new TokenService(Base64.encoder.encodeToString(new byte[8]), "PT15M", "P7D")

        then:
        thrown(IllegalStateException)
    }

    def "field encryption round trips and hides the plaintext"() {
        given:
        FieldEncryptor.setKey(PII_KEY_B64)

        when:
        def ciphertext = FieldEncryptor.encrypt("AB1234567")

        then:
        FieldEncryptor.isConfigured()
        ciphertext.startsWith("ENC:")
        !ciphertext.contains("AB1234567")
        FieldEncryptor.decrypt(ciphertext) == "AB1234567"
        FieldEncryptor.encrypt(ciphertext) == ciphertext
        FieldEncryptor.encrypt(null) == null
        FieldEncryptor.decrypt(null) == null
    }

    def "a wrong key cannot decrypt the ciphertext"() {
        given:
        FieldEncryptor.setKey(PII_KEY_B64)
        def ciphertext = FieldEncryptor.encrypt("secret")

        when:
        FieldEncryptor.setKey(Base64.encoder.encodeToString("fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8)))
        FieldEncryptor.decrypt(ciphertext)

        then:
        thrown(IllegalStateException)
    }

    def "a short PII key is refused"() {
        when:
        FieldEncryptor.setKey(Base64.encoder.encodeToString(new byte[16]))

        then:
        thrown(IllegalStateException)
    }

    def "the JPA converter encrypts on write and decrypts on read"() {
        given:
        FieldEncryptor.setKey(PII_KEY_B64)
        def converter = new PiiEncryptionConverter()

        when:
        def stored = converter.convertToDatabaseColumn("AB1234567")

        then:
        stored.startsWith("ENC:")
        converter.convertToEntityAttribute(stored) == "AB1234567"
        converter.convertToDatabaseColumn(null) == null
        converter.convertToEntityAttribute(null) == null
    }

    def "base32 round trips bytes"() {
        given:
        def bytes = "hello-shield".getBytes(StandardCharsets.UTF_8)

        when:
        def encoded = Base32.encode(bytes)

        then:
        Base32.decode(encoded) == bytes
        Base32.decode(encoded.toLowerCase()) == bytes
    }

    def "base32 rejects characters outside the alphabet"() {
        when:
        Base32.decode("not*base32")

        then:
        thrown(IllegalArgumentException)
    }
}
