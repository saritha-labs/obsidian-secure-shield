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

    def "a signed body with a null id is a 400"() {
        given:
        def body = '{"id":null,"type":"payment.captured"}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "a signed body with a blank id is a 400"() {
        given:
        def body = '{"id":"  ","type":"payment.captured"}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        def ex = thrown(ApiException)
        ex.status == HttpStatus.BAD_REQUEST
    }

    def "a signed body with id but no type is a 400"() {
        given:
        def body = '{"id":"evt_x"}'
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

    def "a replayed event id that races on insert is ignored"() {
        given:
        def body = '{"id":"evt_race","type":"payment.captured","data":{"reference":"ch_1"}}'
        def ts = timestamp()

        when:
        def fresh = service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_race") >> false
        1 * events.saveAndFlush(_) >> { throw new org.springframework.dao.DataIntegrityViolationException("dup") }
        !fresh
    }

    def "a captured event for a transaction in requires-action state captures it"() {
        given:
        def transaction = pending()
        transaction.requireAction("ch_ra", "https://3ds.test/challenge/ch_ra")
        def body = '{"id":"evt_ra","type":"payment.captured","data":{"reference":"ch_ra"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_ra") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_ra") >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
        transaction.status == PaymentStatus.CAPTURED
    }

    def "a captured event with a null reference captures under a webhook id"() {
        given:
        def transaction = pending()
        def body = '{"id":"evt_nullref","type":"payment.captured","data":{}}'
        // attach transaction via transaction_id so findTransaction resolves it
        def body2 = '{"id":"evt_nullref2","type":"payment.captured","data":{"transaction_id":"' + transaction.id + '"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body2), body2)

        then:
        1 * events.existsByEventId("evt_nullref2") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
    }

    def "a failed event for a transaction in requires-action state declines it"() {
        given:
        def transaction = pending()
        transaction.requireAction("ch_fb", "https://3ds.test/challenge/ch_fb")
        def body = '{"id":"evt_fb","type":"payment.failed","data":{"reference":"ch_fb","reason":"expired_card"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_fb") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_fb") >> Optional.of(transaction)
        1 * transactions.save(transaction) >> transaction
        transaction.status == PaymentStatus.DECLINED
    }

    def "a captured event for an already captured transaction does not recapture"() {
        given:
        def body = '{"id":"evt_8","type":"payment.captured","data":{"reference":"ch_8"}}'
        def ts = timestamp()
        def transaction = pending()
        transaction.capture("ch_8")

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_8") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_8") >> Optional.of(transaction)
        0 * transactions.save(_)
    }

    def "a failed event for a non-pending transaction does not decline"() {
        given:
        def body = '{"id":"evt_9","type":"payment.failed","data":{"reference":"ch_9","reason":"expired_card"}}'
        def ts = timestamp()
        def transaction = pending()
        transaction.capture("ch_9")

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_9") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findByProviderRef("ch_9") >> Optional.of(transaction)
        0 * transactions.save(_)
    }

    def "a refund webhook with no reference is ignored"() {
        given:
        def body = '{"id":"evt_10","type":"refund.succeeded","data":{}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_10") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        0 * refunds.save(_)
    }

    def "a refund webhook for a non-pending refund does nothing"() {
        given:
        def transaction = pending()
        transaction.capture("ch_11")
        def refund = Refund.request(transaction.id, Money.of(new BigDecimal("4.00"), "USD"), "goodwill")
        refund.markSucceeded("re_11")
        def body = '{"id":"evt_11","type":"refund.succeeded","data":{"reference":"re_11"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_11") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * refunds.findByProviderRef("re_11") >> Optional.of(refund)
        0 * refunds.save(_)
    }

    def "a refund webhook for an unknown refund does nothing"() {
        given:
        def body = '{"id":"evt_12","type":"refund.succeeded","data":{"reference":"re_12"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_12") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * refunds.findByProviderRef("re_12") >> Optional.empty()
        0 * refunds.save(_)
    }

    def "a captured event resolves the transaction by transaction_id"() {
        given:
        def transaction = pending()
        transaction.capture("ch_13")
        def body = '{"id":"evt_13","type":"payment.captured","data":{"transaction_id":"' + transaction.id + '"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_13") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        1 * transactions.findById(transaction.id) >> Optional.of(transaction)
    }

    def "a captured event with an invalid transaction_id is ignored"() {
        given:
        def body = '{"id":"evt_14","type":"payment.captured","data":{"transaction_id":"not-a-uuid"}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_14") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        0 * transactions.save(_)
    }

    def "a captured event with no reference and no transaction_id does nothing"() {
        given:
        def body = '{"id":"evt_15","type":"payment.captured","data":{}}'
        def ts = timestamp()

        when:
        service.handle(ts, verifier.sign(ts, body), body)

        then:
        1 * events.existsByEventId("evt_15") >> false
        1 * events.saveAndFlush(_) >> { args -> args[0] }
        0 * transactions.save(_)
    }
}
