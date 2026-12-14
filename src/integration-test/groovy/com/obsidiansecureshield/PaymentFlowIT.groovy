package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role
import com.obsidiansecureshield.security.WebhookSignatureVerifier
import org.springframework.beans.factory.annotation.Autowired

import java.time.Instant

import static org.hamcrest.Matchers.hasSize
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class PaymentFlowIT extends AbstractIT {

    @Autowired
    WebhookSignatureVerifier webhookSignatureVerifier

    private String tokenize(String username, String role, String token = "tok_visa_it01",
                            String last4 = "4242") {
        def body = """{"providerToken":"$token","brand":"Visa","last4":"$last4","expMonth":12,"expYear":2030}"""
        def response = mockMvc.perform(post("/api/v1/payments/methods")
                .header("Authorization", bearer(username, role))
                .contentType("application/json").content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath('$.last4').value(last4))
            .andExpect(jsonPath('$.providerToken').doesNotExist())
            .andReturn().response.contentAsString
        return objectMapper.readTree(response).get("id").asText()
    }

    private static String chargeBody(String methodId, String amount) {
        """{"amount":$amount,"currency":"USD","paymentMethodId":"$methodId","description":"fine"}"""
    }

    private String charge(String username, String role, String methodId, String amount, String key) {
        def response = mockMvc.perform(post("/api/v1/payments")
                .header("Authorization", bearer(username, role))
                .header("Idempotency-Key", key)
                .contentType("application/json").content(chargeBody(methodId, amount)))
            .andReturn().response
        return response.contentAsString
    }

    def "a member tokenizes a card, pays a fine and the debt goes down"() {
        given:
        createMember("payer1", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer1", "MEMBER")

        when:
        def payload = charge("payer1", "MEMBER", methodId, "4.00", "pay-key-1")

        then:
        def parsed = objectMapper.readTree(payload)
        parsed.get("status").asText() == "CAPTURED"
        parsed.get("nextActionUrl").isNull()

        and:
        mockMvc.perform(get("/api/v1/members/me")
                .header("Authorization", bearer("payer1", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.outstandingFines').value("6.00 USD"))
    }

    def "a replayed idempotency key returns the first payment and does not charge twice"() {
        given:
        createMember("payer2", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer2", "MEMBER", "tok_visa_it02", "1234")
        def first = objectMapper.readTree(charge("payer2", "MEMBER", methodId, "4.00", "pay-key-2"))
        def replay = objectMapper.readTree(charge("payer2", "MEMBER", methodId, "4.00", "pay-key-2"))

        expect:
        replay.get("transactionId").asText() == first.get("transactionId").asText()

        and:
        mockMvc.perform(get("/api/v1/members/me")
                .header("Authorization", bearer("payer2", "MEMBER")))
            .andExpect(jsonPath('$.outstandingFines').value("6.00 USD"))
    }

    def "a charge needs an idempotency key and a known payment method"() {
        given:
        createMember("payer3", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer3", "MEMBER", "tok_visa_it03", "5555")

        expect:
        mockMvc.perform(post("/api/v1/payments")
                .header("Authorization", bearer("payer3", "MEMBER"))
                .contentType("application/json").content(chargeBody(methodId, "4.00")))
            .andExpect(status().isBadRequest())

        mockMvc.perform(post("/api/v1/payments")
                .header("Authorization", bearer("payer3", "MEMBER"))
                .header("Idempotency-Key", "pay-key-3")
                .contentType("application/json").content(chargeBody(UUID.randomUUID().toString(), "4.00")))
            .andExpect(status().isNotFound())
    }

    def "a declined card is recorded and returns 402"() {
        given:
        createMember("payer4", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer4", "MEMBER", "tok_declined_it04", "9999")

        expect:
        mockMvc.perform(post("/api/v1/payments")
                .header("Authorization", bearer("payer4", "MEMBER"))
                .header("Idempotency-Key", "pay-key-4")
                .contentType("application/json").content(chargeBody(methodId, "4.00")))
            .andExpect(status().isPaymentRequired())
    }

    def "a large charge needs 3-D Secure and settles after a valid challenge"() {
        given:
        createMember("payer5", Role.MEMBER, new BigDecimal("100.00"))
        def methodId = tokenize("payer5", "MEMBER", "tok_visa_it05", "1111")

        when:
        def challenge = objectMapper.readTree(charge("payer5", "MEMBER", methodId, "75.00", "pay-key-5"))

        then:
        challenge.get("status").asText() == "REQUIRES_ACTION"
        challenge.get("nextActionUrl").asText().startsWith("https://3ds.payments.test/")
        def transactionId = challenge.get("transactionId").asText()

        and:
        mockMvc.perform(post("/api/v1/payments/$transactionId/confirm")
                .header("Authorization", bearer("payer5", "MEMBER"))
                .param("challengeToken", "challenge-passed"))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("CAPTURED"))

        and:
        mockMvc.perform(get("/api/v1/members/me")
                .header("Authorization", bearer("payer5", "MEMBER")))
            .andExpect(jsonPath('$.outstandingFines').value("25.00 USD"))
    }

    def "a denied challenge fails the payment and leaves the debt"() {
        given:
        createMember("payer6", Role.MEMBER, new BigDecimal("100.00"))
        def methodId = tokenize("payer6", "MEMBER", "tok_visa_it06", "2222")
        def transactionId = objectMapper.readTree(
            charge("payer6", "MEMBER", methodId, "75.00", "pay-key-6")).get("transactionId").asText()

        expect:
        mockMvc.perform(post("/api/v1/payments/$transactionId/confirm")
                .header("Authorization", bearer("payer6", "MEMBER"))
                .param("challengeToken", "denied-by-user"))
            .andExpect(status().isPaymentRequired())

        mockMvc.perform(get("/api/v1/members/me")
                .header("Authorization", bearer("payer6", "MEMBER")))
            .andExpect(jsonPath('$.outstandingFines').value("100.00 USD"))
    }

    def "a librarian refunds a payment and the debt returns"() {
        given:
        createMember("payer7", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer7", "MEMBER", "tok_visa_it07", "7777")
        def transactionId = objectMapper.readTree(
            charge("payer7", "MEMBER", methodId, "4.00", "pay-key-7")).get("transactionId").asText()

        expect:
        mockMvc.perform(post("/api/v1/payments/$transactionId/refunds")
                .header("Authorization", bearer("payer7", "MEMBER"))
                .contentType("application/json")
                .content('{"amount":2.00,"currency":"USD","reason":"goodwill"}'))
            .andExpect(status().isForbidden())

        mockMvc.perform(post("/api/v1/payments/$transactionId/refunds")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json")
                .content('{"amount":2.00,"currency":"USD","reason":"goodwill"}'))
            .andExpect(status().isCreated())
            .andExpect(jsonPath('$.status').value("SUCCEEDED"))

        mockMvc.perform(get("/api/v1/members/me")
                .header("Authorization", bearer("payer7", "MEMBER")))
            .andExpect(jsonPath('$.outstandingFines').value("8.00 USD"))
    }

    def "card data is rejected and the member can list and delete the saved method"() {
        given:
        createMember("payer8", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer8", "MEMBER", "tok_visa_it08", "8888")

        expect:
        mockMvc.perform(post("/api/v1/payments/methods")
                .header("Authorization", bearer("payer8", "MEMBER"))
                .contentType("application/json")
                .content('{"providerToken":"4242424242424242","brand":"Visa","last4":"4242",' +
                    '"expMonth":12,"expYear":2030}'))
            .andExpect(status().isBadRequest())

        mockMvc.perform(get("/api/v1/payments/methods")
                .header("Authorization", bearer("payer8", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$', hasSize(1)))

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/v1/payments/methods/$methodId")
                .header("Authorization", bearer("payer8", "MEMBER")))
            .andExpect(status().isNoContent())

        mockMvc.perform(get("/api/v1/payments/methods")
                .header("Authorization", bearer("payer8", "MEMBER")))
            .andExpect(jsonPath('$', hasSize(0)))
    }

    def "a member cannot read another member's payment"() {
        given:
        createMember("payer9", Role.MEMBER, new BigDecimal("10.00"))
        createMember("payer10", Role.MEMBER, new BigDecimal("10.00"))
        def methodId = tokenize("payer9", "MEMBER", "tok_visa_it09", "4545")
        def transactionId = objectMapper.readTree(
            charge("payer9", "MEMBER", methodId, "4.00", "pay-key-9")).get("transactionId").asText()

        expect:
        mockMvc.perform(get("/api/v1/payments/$transactionId")
                .header("Authorization", bearer("payer10", "MEMBER")))
            .andExpect(status().isNotFound())
    }

    def "a webhook needs a valid signature, is processed once and the replay is flagged"() {
        given:
        def timestamp = String.valueOf(Instant.now().getEpochSecond())
        def body = '{"id":"evt_it_1","type":"payment.captured","data":{"reference":"ch_it_1"}}'
        def signature = webhookSignatureVerifier.sign(timestamp, body)

        expect:
        mockMvc.perform(post("/api/v1/payments/webhook")
                .header("X-Payment-Timestamp", timestamp)
                .header("X-Payment-Signature", "deadbeef")
                .contentType("application/json").content(body))
            .andExpect(status().isUnauthorized())

        mockMvc.perform(post("/api/v1/payments/webhook")
                .header("X-Payment-Timestamp", timestamp)
                .header("X-Payment-Signature", signature)
                .contentType("application/json").content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.received').value(true))
            .andExpect(jsonPath('$.duplicate').value(false))

        mockMvc.perform(post("/api/v1/payments/webhook")
                .header("X-Payment-Timestamp", timestamp)
                .header("X-Payment-Signature", signature)
                .contentType("application/json").content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.duplicate').value(true))
    }

    def "an anonymous caller cannot use the payment API"() {
        expect:
        mockMvc.perform(get("/api/v1/payments/methods"))
            .andExpect(status().isUnauthorized())
    }

    def "an admin reconciles the ledger with the provider settlements"() {
        given:
        def from = Instant.now().minusSeconds(3600)
        def to = Instant.now().plusSeconds(60)

        expect:
        mockMvc.perform(get("/api/v1/admin/payments/reconciliation")
                .header("Authorization", bearer("admin", "ADMIN"))
                .param("from", from.toString())
                .param("to", to.toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.ledgerCount').isNumber())
            .andExpect(jsonPath('$.providerTotal').exists())

        mockMvc.perform(get("/api/v1/admin/payments/reconciliation")
                .header("Authorization", bearer("payer1", "MEMBER"))
                .param("from", from.toString())
                .param("to", to.toString()))
            .andExpect(status().isForbidden())
    }
}
