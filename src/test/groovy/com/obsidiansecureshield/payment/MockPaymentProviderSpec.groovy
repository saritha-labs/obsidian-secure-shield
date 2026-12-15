package com.obsidiansecureshield.payment

import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.exception.ApiException
import spock.lang.Specification

import java.time.Instant

class MockPaymentProviderSpec extends Specification {

    private final MockPaymentProvider provider = new MockPaymentProvider(new BigDecimal("50.00"))

    private static ChargeCommand command(String token, String amount) {
        new ChargeCommand(token, Money.of(new BigDecimal(amount), "USD"), "key-1", "fine")
    }

    def "a small charge is captured and appears in the settlement report"() {
        when:
        def result = provider.authorize(command("tok_visa_001", "4.00"))

        then:
        result.status() == ProviderStatus.CAPTURED
        result.reference().startsWith("ch_")

        and:
        def settlements = provider.settlements(Instant.now().minusSeconds(60), Instant.now().plusSeconds(60))
        settlements.size() == 1
        settlements[0].amount() == Money.of(new BigDecimal("4.00"), "USD")
    }

    def "a charge above the threshold needs 3-D Secure"() {
        when:
        def result = provider.authorize(command("tok_visa_002", "75.00"))

        then:
        result.status() == ProviderStatus.REQUIRES_ACTION
        result.nextActionUrl().contains(result.reference())
    }

    def "a declined token is declined with a safe reason code"() {
        when:
        def result = provider.authorize(command("tok_declined_003", "4.00"))

        then:
        result.status() == ProviderStatus.DECLINED
        result.declineCode() == "insufficient_funds"
    }

    def "a broken provider token raises a provider outage"() {
        when:
        provider.authorize(command("tok_broken_004", "4.00"))

        then:
        thrown(IllegalStateException)
    }

    def "a challenge must be supplied and a denied challenge fails"() {
        given:
        def reference = provider.authorize(command("tok_visa_005", "60.00")).reference()

        when:
        provider.capture(reference, null)

        then:
        def missing = thrown(ApiException)
        missing.status.value() == 402

        when:
        provider.capture(reference, " ")

        then:
        thrown(ApiException)

        when:
        def denied = provider.capture(provider.authorize(command("tok_visa_005b", "60.00")).reference(), "denied-by-user")

        then:
        denied.status() == ProviderStatus.DECLINED
        denied.declineCode() == "sca_failed"
    }

    def "a valid challenge captures the charge"() {
        given:
        def reference = provider.authorize(command("tok_visa_006", "60.00")).reference()

        when:
        def result = provider.capture(reference, "challenge-passed")

        then:
        result.status() == ProviderStatus.CAPTURED
        provider.settlements(Instant.now().minusSeconds(60), Instant.now().plusSeconds(60))*.reference() == [reference]
    }

    def "a capture for an unknown authorization fails"() {
        expect:
        provider.capture("ch_unknown", "challenge").declineCode() == "unknown_authorization"
    }

    def "a refund must not exceed the captured amount"() {
        given:
        def reference = provider.authorize(command("tok_visa_007", "10.00")).reference()

        when:
        def refund = provider.refund(reference, Money.of(new BigDecimal("4.00"), "USD"))

        then:
        refund.status() == ProviderStatus.REFUNDED
        refund.reference().startsWith("re_")

        when:
        def over = provider.refund(reference, Money.of(new BigDecimal("7.00"), "USD"))

        then:
        over.status() == ProviderStatus.FAILED
        over.declineCode() == "refund_exceeds_capture"
    }

    def "a refund for an unknown charge fails"() {
        expect:
        provider.refund("ch_unknown", Money.of(BigDecimal.ONE, "USD")).declineCode() == "unknown_charge"
    }

    def "settlements outside the window are not reported"() {
        given:
        provider.authorize(command("tok_visa_008", "4.00"))

        expect:
        provider.settlements(Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200)).isEmpty()
        provider.settlements(Instant.now().minusSeconds(7200), Instant.now().minusSeconds(3600)).isEmpty()
    }
}
