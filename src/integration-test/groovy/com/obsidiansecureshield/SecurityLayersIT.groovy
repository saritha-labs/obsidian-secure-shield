package com.obsidiansecureshield

import com.fasterxml.jackson.databind.JsonNode
import com.obsidiansecureshield.domain.Role
import org.springframework.mock.web.MockHttpSession
import org.springframework.test.web.servlet.MvcResult

import static org.hamcrest.Matchers.endsWith
import static org.hamcrest.Matchers.hasItem
import static org.hamcrest.Matchers.not
import static org.hamcrest.Matchers.startsWith
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class SecurityLayersIT extends AbstractIT {

    def "anonymous request is rejected with correlation id and security headers"() {
        expect:
        mockMvc.perform(get("/api/v1/members/me").header("X-Correlation-Id", "corr-12345678"))
            .andExpect(status().isUnauthorized())
            .andExpect(header().string("X-Correlation-Id", "corr-12345678"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Content-Security-Policy",
                "default-src 'none'; frame-ancestors 'none'; base-uri 'none'"))
    }

    def "profile is masked and secrets are never serialized"() {
        expect:
        mockMvc.perform(get("/api/v1/members/me").header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.username').value("alice"))
            .andExpect(jsonPath('$.maskedGovernmentId').value(endsWith("4567")))
            .andExpect(jsonPath('$.maskedGovernmentId').value(startsWith("*")))
            .andExpect(jsonPath('$.maskedPhone').value(endsWith("1234")))
            .andExpect(jsonPath('$.passwordHash').doesNotExist())
            .andExpect(jsonPath('$.mfaSecret').doesNotExist())
            .andExpect(header().string("Deprecation", "true"))
    }

    def "object ownership is enforced by PostAuthorize"() {
        expect:
        mockMvc.perform(get("/api/v1/members/librarian")
                .header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isForbidden())

        mockMvc.perform(get("/api/v1/members/alice")
                .header("Authorization", bearer("librarian", "LIBRARIAN")))
            .andExpect(status().isOk())
    }

    def "librarian list uses PostFilter and never leaks secrets"() {
        expect:
        mockMvc.perform(get("/api/v1/members")
                .header("Authorization", bearer("librarian", "LIBRARIAN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$[*].username', hasItem("alice")))
            .andExpect(jsonPath('$[*].username', not(hasItem("suspect"))))
            .andExpect(jsonPath('$[0].passwordHash').doesNotExist())
    }

    def "API key auth grants only the service role"() {
        given:
        def apiKey = "svc_2d4ba4ff9593463214d7d57e22bfe3a5"

        expect:
        mockMvc.perform(get("/api/v1/service/ping").header("X-API-Key", apiKey))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("ok"))

        mockMvc.perform(get("/api/v1/service/ping").header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isForbidden())

        mockMvc.perform(get("/api/v1/service/ping").header("X-API-Key", "wrong-key"))
            .andExpect(status().isUnauthorized())
    }

    def "a duplicate idempotency key is rejected"() {
        given:
        createMember("idem-payer", Role.MEMBER, new BigDecimal("10.00"))
        def body = '{"amount":1.00,"currency":"USD"}'

        expect:
        mockMvc.perform(post("/api/v1/members/idem-payer/fines/payments")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .header("Idempotency-Key", "demo-idem-1")
                .contentType("application/json").content(body))
            .andExpect(status().isOk())

        mockMvc.perform(post("/api/v1/members/idem-payer/fines/payments")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .header("Idempotency-Key", "demo-idem-1")
                .contentType("application/json").content(body))
            .andExpect(status().isConflict())
    }

    def "overpayment is rejected by the domain"() {
        given:
        createMember("over-payer", Role.MEMBER, BigDecimal.ZERO)

        expect:
        mockMvc.perform(post("/api/v1/members/over-payer/fines/payments")
                .header("Authorization", bearer("librarian", "LIBRARIAN"))
                .contentType("application/json")
                .content('{"amount":5.00,"currency":"USD"}'))
            .andExpect(status().isBadRequest())
    }

    def "PII is encrypted at rest"() {
        when:
        def stored = jdbcTemplate.queryForObject(
            "select government_id_number from members where username = 'alice'", String)

        then:
        stored.startsWith("ENC:")
        !stored.contains("AB1234567")
    }

    def "an account locks after five failed logins"() {
        given:
        createMember("locky", Role.MEMBER, BigDecimal.ZERO)
        def badLogin = '{"username":"locky","password":"wrong-password"}'

        when:
        5.times {
            mockMvc.perform(post("/api/v1/auth/login")
                    .contentType("application/json").content(badLogin))
                .andExpect(status().isUnauthorized())
        }

        then:
        mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content('{"username":"locky","password":"' + DEMO_PASSWORD + '"}'))
            .andExpect(status().isLocked())
    }

    def "GDPR erasure removes PII and hides the member"() {
        given:
        createMember("eraseme", Role.MEMBER, BigDecimal.ZERO)
        def token = bearer("eraseme", "MEMBER")
        def erasedBefore = jdbcTemplate.queryForObject(
            "select count(*) from members where deleted = true and username like 'erased-%'", Integer)

        expect:
        mockMvc.perform(delete("/api/v1/compliance/me").header("Authorization", token))
            .andExpect(status().isOk())

        mockMvc.perform(get("/api/v1/members/me").header("Authorization", token))
            .andExpect(status().isNotFound())

        jdbcTemplate.queryForObject(
            "select count(*) from members where deleted = true and username like 'erased-%'", Integer)
            == erasedBefore + 1
    }

    def "MFA is required after enrollment"() {
        given:
        createMember("mfauser", Role.MEMBER, BigDecimal.ZERO)
        def token = bearer("mfauser", "MEMBER")

        def enrollBody = mockMvc.perform(post("/api/v1/auth/mfa/enroll")
                .header("Authorization", token))
            .andExpect(status().isOk())
            .andReturn().response.contentAsString
        JsonNode enrolled = objectMapper.readTree(enrollBody)
        def secret = enrolled.get("secret").asText()

        expect:
        mockMvc.perform(post("/api/v1/auth/mfa/activate")
                .header("Authorization", token)
                .contentType("application/json")
                .content('{"totpCode":"' + totpService.currentCode(secret) + '"}'))
            .andExpect(status().isOk())

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content('{"username":"mfauser","password":"' + DEMO_PASSWORD + '"}'))
            .andExpect(status().isUnauthorized())

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content('{"username":"mfauser","password":"' + DEMO_PASSWORD
                    + '","totpCode":"' + totpService.currentCode(secret) + '"}'))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.accessToken').isNotEmpty())
    }

    def "session login requires CSRF and the session is reused"() {
        given:
        def body = '{"username":"alice","password":"' + DEMO_PASSWORD + '"}'

        when:
        def withoutToken = mockMvc.perform(post("/api/v1/session/login")
            .contentType("application/json").content(body))

        then:
        withoutToken.andExpect(status().isForbidden())

        when:
        MvcResult login = mockMvc.perform(post("/api/v1/session/login")
                .with(csrf())
                .contentType("application/json").content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.username').value("alice"))
            .andReturn()
        def session = (MockHttpSession) login.request.getSession(false)

        then:
        session != null

        when:
        def reused = mockMvc.perform(get("/api/v1/session/me").session(session))

        then:
        reused.andExpect(status().isOk())
            .andExpect(jsonPath('$.username').value("alice"))
    }

    def "actuator health is public and other endpoints are not exposed"() {
        expect:
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk())

        // Actuator endpoints other than health/info require HTTP Basic ADMIN.
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized())

        mockMvc.perform(get("/actuator/env").with(httpBasic("admin", DEMO_PASSWORD)))
            .andExpect(status().isNotFound())
    }

    def "v2 endpoint is served with a version header"() {
        expect:
        mockMvc.perform(get("/api/v2/members/me").header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(header().string("X-API-Version", "2"))
    }
}
