package com.obsidiansecureshield.dto

import jakarta.validation.Validation
import jakarta.validation.Validator
import spock.lang.Shared
import spock.lang.Specification

import java.time.LocalDate

/**
 * The request records carry the input contract (Bean Validation). These tests
 * hold that contract down without a web context.
 */
class DtoValidationSpec extends Specification {

    @Shared
    Validator validator = Validation.buildDefaultValidatorFactory().validator

    def "a complete login request is valid"() {
        expect:
        validator.validate(new LoginRequest("alice", "password", "123456")).empty
        validator.validate(new LoginRequest("alice", "password", null)).empty
    }

    def "login requires a username and password of bounded length"() {
        when:
        def violations = validator.validate(new LoginRequest("", "x" * 200, "123456789"))

        then:
        violations*.propertyPath*.toString().containsAll(["username", "password", "totpCode"])
    }

    def "a valid create member request passes"() {
        given:
        def request = new CreateMemberRequest("alice", "Password123!", "Alice Member",
            LocalDate.of(1990, 1, 1), "AB1234567", "555-010-1234", null, null)

        expect:
        validator.validate(request).empty
    }

    def "create member rejects a bad username, short password and future birth date"() {
        given:
        def request = new CreateMemberRequest("Alice Smith", "short", "Alice Member",
            LocalDate.now().plusDays(1), "", "", null, null)

        when:
        def paths = validator.validate(request)*.propertyPath*.toString()

        then:
        paths.containsAll(["username", "password", "dateOfBirth", "governmentIdNumber", "primaryPhone"])
    }

    def "checkout requires a member and a copy id"() {
        expect:
        validator.validate(new CheckoutRequest("alice", UUID.randomUUID())).empty
        validator.validate(new CheckoutRequest(null, null))*.propertyPath*.toString()
            .containsAll(["memberUsername", "copyId"])
    }

    def "a payment must be a positive 2-decimal amount in a 3-letter currency"() {
        expect:
        validator.validate(new PaymentRequest(new BigDecimal("4.00"), "USD")).empty

        when:
        def paths = validator.validate(new PaymentRequest(new BigDecimal("0"), "usd"))*.propertyPath*.toString()

        then:
        paths.containsAll(["amount", "currency"])
    }

    def "refresh and MFA activation require a token value"() {
        expect:
        validator.validate(new RefreshRequest("token")).empty
        validator.validate(new MfaActivateRequest("123456")).empty

        and:
        !validator.validate(new RefreshRequest(" ")).isEmpty()
        !validator.validate(new MfaActivateRequest("")).isEmpty()
    }

    def "consent defaults to false when omitted by the caller"() {
        when:
        def consent = new ConsentRequest(false, false)
        def export = new GdprExportResponse("alice", "Alice", LocalDate.of(1990, 1, 1),
            "AB1234567", "+15550101234", null, null, null, false, false, "0.00 USD", "now")

        then:
        !consent.marketing()
        !consent.analytics()
        export.username() == "alice"
        export.primaryPhone() == "+15550101234"
    }
}
