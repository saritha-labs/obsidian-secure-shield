package com.obsidiansecureshield.domain

import spock.lang.Specification

import java.math.BigDecimal
import java.time.LocalDate

class DomainInvariantSpec extends Specification {

    private static final String HASH = "x" * 60

    def "money never goes negative and only subtracts the same currency"() {
        when:
        Money.of(new BigDecimal("-1.00"), "USD")

        then:
        thrown(IllegalArgumentException)

        when:
        Money.of(new BigDecimal("10.00"), "USD")
            .minus(Money.of(new BigDecimal("11.00"), "USD"))

        then:
        thrown(IllegalStateException)
    }

    def "money rejects a different currency"() {
        given:
        def ten = Money.of(new BigDecimal("10.00"), "USD")

        when:
        ten.plus(Money.of(BigDecimal.ONE, "EUR"))

        then:
        thrown(IllegalArgumentException)
    }

    def "payment cannot exceed debt or be negative"() {
        given:
        def member = Member.register("pay-test", HASH, "Pay Test",
            LocalDate.of(1990, 1, 1), "ID123", "555-010-1234")
        member.chargeFine(Money.of(new BigDecimal("5.00"), "USD"))

        when:
        member.recordPayment(Money.of(new BigDecimal("6.00"), "USD"))

        then:
        thrown(IllegalArgumentException)

        when:
        member.recordPayment(Money.of(BigDecimal.ZERO, "USD"))

        then:
        thrown(IllegalArgumentException)

        when:
        member.recordPayment(Money.of(new BigDecimal("3.00"), "USD"))

        then:
        member.outstandingFines.amount().compareTo(new BigDecimal("2.00")) == 0
        member.totalFeesPaid.amount().compareTo(new BigDecimal("3.00")) == 0
    }

    def "a minor needs a guardian before borrowing"() {
        given:
        def minor = Member.register("minor-test", HASH, "Minor",
            LocalDate.now().minusYears(10), "ID456", "555-010-1234")

        expect:
        minor.isMinor()
        !minor.canBorrow(0, 5, Money.of(BigDecimal.TEN, "USD"))

        when:
        minor.registerGuardian("Guardian", "555-010-9999")

        then:
        minor.canBorrow(0, 5, Money.of(BigDecimal.TEN, "USD"))
    }

    def "a suspended member cannot borrow"() {
        given:
        def member = Member.register("susp-test", HASH, "Suspended",
            LocalDate.of(1990, 1, 1), "ID789", "555-010-1234")

        when:
        member.suspend("test")

        then:
        !member.canBorrow(0, 5, Money.of(BigDecimal.TEN, "USD"))
        member.suspensionReason == "test"
    }

    def "erasure removes PII and soft deletes the member"() {
        given:
        def member = Member.register("erase-test", HASH, "Erase Me",
            LocalDate.of(1990, 1, 1), "SECRET-42", "555-010-1234")

        when:
        member.anonymizeForErasure()

        then:
        member.governmentIdNumber == null
        member.primaryPhone == null
        member.deleted
        member.username.startsWith("erased-")
    }

    def "sanitizer rejects markup and normalizes phones"() {
        when:
        InputSanitizer.safeText("<script>alert(1)</script>")

        then:
        thrown(IllegalArgumentException)

        expect:
        InputSanitizer.normalizePhone("(555) 010-1234") == "+15550101234"
        InputSanitizer.normalizePhone("+44 7700 900123") == "+447700900123"

        when:
        InputSanitizer.normalizePhone("123")

        then:
        thrown(IllegalArgumentException)
    }
}
