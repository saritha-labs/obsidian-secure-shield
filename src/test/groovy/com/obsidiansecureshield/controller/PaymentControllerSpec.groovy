package com.obsidiansecureshield.controller

import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.dto.ChargeRequest
import com.obsidiansecureshield.dto.PaymentMethodResponse
import com.obsidiansecureshield.dto.PaymentResponse
import com.obsidiansecureshield.dto.ReconciliationResponse
import com.obsidiansecureshield.dto.RefundRequest
import com.obsidiansecureshield.dto.RefundResponse
import com.obsidiansecureshield.dto.TokenizeCardRequest
import com.obsidiansecureshield.service.CardPaymentService
import com.obsidiansecureshield.service.PaymentWebhookService
import org.springframework.http.HttpStatus
import org.springframework.security.core.Authentication
import spock.lang.Specification

import java.time.Instant

class PaymentControllerSpec extends Specification {

    private final CardPaymentService cardPaymentService = Mock()
    private final PaymentWebhookService paymentWebhookService = Mock()
    private final Authentication authentication = Mock()

    private final PaymentController controller = new PaymentController(cardPaymentService)
    private final PaymentAdminController adminController = new PaymentAdminController(cardPaymentService)
    private final PaymentWebhookController webhookController =
        new PaymentWebhookController(paymentWebhookService)

    def setup() {
        authentication.getName() >> "alice"
    }

    private static PaymentResponse payment(String status = "CAPTURED") {
        new PaymentResponse("tx-1", status, "4.00", "USD", "4242", "ch_1",
            status == "REQUIRES_ACTION", null, null, Instant.now().toString())
    }

    def "tokenizing a card returns 201 with masked data"() {
        given:
        def request = new TokenizeCardRequest("tok_visa_1234", "Visa", "4242", 12, 2030)

        when:
        def response = controller.tokenize(authentication, request)

        then:
        1 * cardPaymentService.tokenize("alice", request) >>
            new PaymentMethodResponse("pm-1", "Visa", "4242", 12, 2030, false)
        response.statusCode == HttpStatus.CREATED
        response.body.last4 == "4242"
    }

    def "listing and removing methods delegates to the service"() {
        given:
        def id = UUID.randomUUID()

        when:
        def listed = controller.methods(authentication)

        then:
        1 * cardPaymentService.methods("alice") >> []

        when:
        def removed = controller.removeMethod(authentication, id)

        then:
        1 * cardPaymentService.removeMethod("alice", id)
        listed.isEmpty()
        removed.statusCode == HttpStatus.NO_CONTENT
    }

    def "a charge passes the idempotency key to the service"() {
        given:
        def request = new ChargeRequest(new BigDecimal("4.00"), "USD", UUID.randomUUID(), "fine")

        when:
        def response = controller.charge(authentication, "key-1", request)

        then:
        1 * cardPaymentService.charge("alice", request, "key-1") >> payment()
        response.statusCode == HttpStatus.CREATED
        response.body.status == "CAPTURED"
    }

    def "history, get and confirm read the member's own payments"() {
        given:
        def id = UUID.randomUUID()

        when:
        def history = controller.history(authentication)
        def one = controller.get(authentication, id)
        def confirmed = controller.confirm(authentication, id, "challenge")

        then:
        1 * cardPaymentService.history("alice") >> [payment()]
        1 * cardPaymentService.get("alice", id) >> payment("REQUIRES_ACTION")
        1 * cardPaymentService.confirm("alice", id, "challenge") >> payment()
        history.size() == 1
        one.requiresAction
        !confirmed.requiresAction
    }

    def "a refund is created with the amount and reason"() {
        given:
        def id = UUID.randomUUID()
        def request = new RefundRequest(new BigDecimal("4.00"), "USD", "goodwill")

        when:
        def response = controller.refund(id, request)

        then:
        1 * cardPaymentService.refund(id, Money.of(new BigDecimal("4.00"), "USD"), "goodwill") >>
            new RefundResponse("re-1", id.toString(), "SUCCEEDED", "4.00", "USD", "re_1",
                Instant.now().toString())
        response.statusCode == HttpStatus.CREATED
        response.body.status == "SUCCEEDED"
    }

    def "the admin reconciliation endpoint passes the range"() {
        given:
        def from = Instant.now().minusSeconds(600)
        def to = Instant.now()

        when:
        def response = adminController.reconciliation(from, to)

        then:
        1 * cardPaymentService.reconcile(from, to) >>
            new ReconciliationResponse(from.toString(), to.toString(), 0, 0,
                [], [], [], "0.00 USD", "0.00 USD", true)
        response.balanced
    }

    def "the webhook controller reports a duplicate"() {
        given:
        def body = '{"id":"evt_1","type":"payment.captured"}'
        def request = new org.springframework.mock.web.MockHttpServletRequest()
        request.content = body.getBytes(java.nio.charset.StandardCharsets.UTF_8)

        when:
        def response = webhookController.handle("123", "signature", request)

        then:
        1 * paymentWebhookService.handle("123", "signature", body) >> false
        response.body.received
        response.body.duplicate
    }
}
