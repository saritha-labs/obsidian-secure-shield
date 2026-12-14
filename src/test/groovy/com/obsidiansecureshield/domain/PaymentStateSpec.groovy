package com.obsidiansecureshield.domain

import com.obsidiansecureshield.security.FieldEncryptor
import spock.lang.Specification

class PaymentStateSpec extends Specification {

    private static final String HASH = "x" * 60

    def setup() {
        FieldEncryptor.setKey(Base64.encoder.encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
    }

    private static PaymentTransaction pending(String amount = "10.00") {
        PaymentTransaction.start("alice", Money.of(new BigDecimal(amount), "USD"), "mock", "4242", "key-1", "fine")
    }

    def "a new payment starts pending and cannot start without an idempotency key"() {
        when:
        def payment = pending()

        then:
        payment.status == PaymentStatus.PENDING
        payment.refundable() == Money.of(new BigDecimal("10.00"), "USD")

        when:
        PaymentTransaction.start("alice", Money.of(BigDecimal.ONE, "USD"), "mock", "4242", " ", "fine")

        then:
        thrown(IllegalArgumentException)
    }

    def "a zero or negative amount cannot start a payment"() {
        when:
        PaymentTransaction.start("alice", Money.zero("USD"), "mock", "4242", "key-2", "fine")

        then:
        thrown(IllegalArgumentException)
    }

    def "pending can move to captured, but a captured payment cannot be captured twice"() {
        given:
        def payment = pending()

        when:
        payment.capture("ch_1")

        then:
        payment.status == PaymentStatus.CAPTURED
        payment.providerRef == "ch_1"

        when:
        payment.capture("ch_2")

        then:
        thrown(IllegalStateException)
    }

    def "a challenge is required before a captured payment and clears after capture"() {
        given:
        def payment = pending("60.00")

        when:
        payment.requireAction("ch_1", "https://3ds.test/challenge/ch_1")

        then:
        payment.status == PaymentStatus.REQUIRES_ACTION
        payment.providerRef == "ch_1"
        payment.nextActionUrl.startsWith("https://3ds.test")

        when:
        payment.capture("ch_1")

        then:
        payment.nextActionUrl == null
        payment.status == PaymentStatus.CAPTURED
    }

    def "a challenge without a reference or a URL is refused"() {
        when:
        pending().requireAction("ch_1", null)

        then:
        thrown(IllegalArgumentException)

        when:
        pending().requireAction(null, "https://3ds.test/x")

        then:
        thrown(IllegalArgumentException)
    }

    def "a declined payment is terminal and a captured payment cannot be declined"() {
        given:
        def declined = pending()
        def captured = pending()
        captured.capture("ch_1")

        when:
        declined.decline("insufficient_funds")

        then:
        declined.status == PaymentStatus.DECLINED
        declined.failureReason == "insufficient_funds"

        when:
        captured.decline("late")

        then:
        thrown(IllegalStateException)
    }

    def "a partial refund stays open and a full refund closes the payment"() {
        given:
        def payment = pending("10.00")
        payment.capture("ch_1")

        when:
        payment.refund(Money.of(new BigDecimal("4.00"), "USD"))

        then:
        payment.status == PaymentStatus.PARTIALLY_REFUNDED
        payment.refundable() == Money.of(new BigDecimal("6.00"), "USD")

        when:
        payment.refund(Money.of(new BigDecimal("6.00"), "USD"))

        then:
        payment.status == PaymentStatus.REFUNDED
        payment.refundable() == Money.zero("USD")
    }

    def "a refund above the refundable amount is refused"() {
        given:
        def payment = pending("10.00")
        payment.capture("ch_1")

        when:
        payment.refund(Money.of(new BigDecimal("11.00"), "USD"))

        then:
        thrown(IllegalArgumentException)
    }

    def "an uncaptured payment cannot be refunded"() {
        when:
        pending().refund(Money.of(BigDecimal.ONE, "USD"))

        then:
        thrown(IllegalStateException)
    }

    def "a settlement failure reverses a captured payment"() {
        given:
        def payment = pending()
        payment.capture("ch_1")

        when:
        payment.reverse("settlement_failed")

        then:
        payment.status == PaymentStatus.REFUNDED
        payment.refundable() == Money.zero("USD")
    }

    def "a reversed payment cannot fail"() {
        given:
        def payment = pending()
        payment.capture("ch_1")
        payment.reverse("settlement_failed")

        when:
        payment.fail("late")

        then:
        thrown(IllegalStateException)
    }

    def "a stored payment method reports expiry and hides its token"() {
        given:
        def method = PaymentMethod.store("alice", "mock", "tok_visa_1234", "Visa", "1234",
            12, 2030, "f" * 64)

        expect:
        !method.expired
        method.masked() == "Visa ****1234"
        method.token == "tok_visa_1234"

        when:
        method.deactivate()

        then:
        !method.active
        !method.token.contains("tok_visa")
    }

    def "an expired card is detected by month"() {
        given:
        def method = PaymentMethod.store("alice", "mock", "tok_visa_1234", "Visa", "1234", 1, 2020, "f" * 64)

        expect:
        method.expired
    }

    def "a payment method needs the last four digits, a valid month and a fingerprint"() {
        when:
        PaymentMethod.store("alice", "mock", "tok_visa_1234", "Visa", "12", 12, 2030, "f" * 64)

        then:
        thrown(IllegalArgumentException)

        when:
        PaymentMethod.store("alice", "mock", "tok_visa_1234", "Visa", "1234", 13, 2030, "f" * 64)

        then:
        thrown(IllegalArgumentException)

        when:
        PaymentMethod.store("alice", "mock", "tok_visa_1234", "Visa", "1234", 12, 2030, "short")

        then:
        thrown(IllegalArgumentException)
    }

    def "a refund restores the debt and cannot exceed the fees paid"() {
        given:
        def member = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))

        when:
        member.recordPayment(Money.of(new BigDecimal("4.00"), "USD"))
        member.reversePayment(Money.of(new BigDecimal("4.00"), "USD"))

        then:
        member.outstandingFines == Money.of(new BigDecimal("10.00"), "USD")
        member.totalFeesPaid == Money.zero("USD")

        when:
        member.reversePayment(Money.of(BigDecimal.ONE, "USD"))

        then:
        thrown(IllegalArgumentException)
    }
}
