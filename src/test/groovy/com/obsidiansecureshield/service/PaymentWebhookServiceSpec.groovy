package com.obsidiansecureshield.service

import com.fasterxml.jackson.databind.ObjectMapper
import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.domain.PaymentStatus
import com.obsidiansecureshield.domain.PaymentTransaction
import com.obsidiansecureshield.domain.Refund
import com.obsidiansecureshield.domain.WebhookEvent
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.repository.PaymentTransactionRepository
import com.obsidiansecureshield.repository.RefundRepository
import com.obsidiansecureshield.repository.WebhookEventRepository
import com.obsidiansecureshield.security.WebhookSignatureVerifier
import org.springframework.http.HttpStatus
import spock.lang.Specification

import java.time.Instant

class PaymentWebhookServiceSpec extends Specification {

    private static final String SECRET = "unit-test-webhook-secret-value"

    private final ObjectMapper objectMapper = new ObjectMapper()
    private final WebhookSignatureVerifier verifier = new WebhookSignatureVerifier(SECRET, 300)
    private final WebhookEventRepository events = Mock()
    private final PaymentTransactionRepository transactions = Mock()
    private final RefundRepository refunds = Mock()
    private final AuditService auditService = Mock()

    private final PaymentWebhookService service = new PaymentWebhookService(objectMapper, verifier,
        events, transactions, refunds, auditService)

    private String timestamp() {
        String.valueOf(Instant.now().getEpochSecond())
    }

    private static PaymentTransaction pending() {
        PaymentTransaction.start("alice", Money.of(new BigDecimal("4.00"), "USD"), "mock", "4242", "key-1", "fine")
    }

    def "a signed payment.captured event captures a pending payment"() {
        given:
        def body = '{"id":"evt_1","type":"payment.captured","data":{"reference":"ch_1"}}'
        def ts = timestamp()
        def transaction = pending()

        when:
        def fresh = service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_1") >> false
        1 * events.saveAndFlush({ it instanceof WebhookEvent && it.eventId == "evt_1" }) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_1") >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
        fresh
        transaction.status == PaymentStatus.CAPTURED
        transaction.providerRef == "ch_1"
    }

    def "a signed payment.failed event declines a pending payment"() {
        given:
        def body = '{"id":"evt_2","type":"payment.failed","data":{"reference":"ch_2","reason":"expired_card"}}'
        def ts = timestamp()
        def transaction = pending()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_2") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_2") >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
        transaction.status == PaymentStatus.DECLINED
    }

    def "a refund webhook completes a pending refund"() {
        given:
        def transaction = pending()
        transaction.capture("ch_3")
        def refund = Refund.request(transaction.id, Money.of(new BigDecimal("4.00"), "USD"), "goodwill")
        def body = '{"id":"evt_3","type":"refund.succeeded","data":{"reference":"re_3"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_3") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * refunds.findByProviderRef("re_3") >> Optional.of(refund)
        1 * refunds.save(refund) >> refund
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
        refund.status == Refund.Status.SUCCEEDED
        transaction.status == PaymentStatus.REFUNDED
    }

    def "a duplicate event id is ignored"() {
        given:
        def body = '{"id":"evt_4","type":"payment.captured","data":{}}'
        def ts = timestamp()

        when:
        def fresh = service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_4") >> true
        0 * events.saveAndFlush(_)
        !fresh
    }

    def "a webhook with a bad signature is rejected"() {
        given:
        def body = '{"id":"evt_5","type":"payment.captured"}'

        when:
        service.handle(timestamp(), "not-a-signature", body)

        then:
        0 * events.saveAndFlush(_)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
    }

    def "a webhook with an old timestamp is rejected"() {
        given:
        def body = '{"id":"evt_6","type":"payment.captured"}'
        def old = String.valueOf(Instant.now().minusSeconds(3600).getEpochSecond())

        when:
        service.handle(old, verifier.sign(old, body), body)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
    }

    def "a signed but malformed body is a 400"() {
        given:
        def body = 'not json'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "a signed body without id or type is a 400"() {
        given:
        def body = '{"data":{}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "an unknown event type is acknowledged and ignored"() {
        given:
        def body = '{"id":"evt_7","type":"customer.updated","data":{}}'
        def ts = timestamp()

        when:
        def fresh = service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_7") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        0 * transactions.save(_)
        fresh
    }
}
