package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AuthFlowIT extends AbstractIT {

    def "refresh rotates the token pair and revokes the old refresh token"() {
        given:
        createMember("refresher", Role.MEMBER, BigDecimal.ZERO)
        def loginBody = """{"username":"refresher","password":"$DEMO_PASSWORD"}"""
        def login = mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json").content(loginBody))
            .andExpect(status().isOk())
            .andReturn().response.contentAsString
        def tokens = objectMapper.readTree(login)
        def refreshToken = tokens.get("refreshToken").asText()
        def accessToken = tokens.get("accessToken").asText()

        expect:
        mockMvc.perform(post("/api/v1/auth/refresh")
                .contentType("application/json").content("""{"refreshToken":"$refreshToken"}"""))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.accessToken').isNotEmpty())

        // Rotation: the used refresh token cannot be replayed.
        mockMvc.perform(post("/api/v1/auth/refresh")
                .contentType("application/json").content("""{"refreshToken":"$refreshToken"}"""))
            .andExpect(status().isUnauthorized())

        // An access token is not accepted where a refresh token is required.
        mockMvc.perform(post("/api/v1/auth/refresh")
                .contentType("application/json").content("""{"refreshToken":"$accessToken"}"""))
            .andExpect(status().isUnauthorized())
    }

    def "logout revokes the access token"() {
        given:
        createMember("logmeout", Role.MEMBER, BigDecimal.ZERO)
        def login = mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content("""{"username":"logmeout","password":"$DEMO_PASSWORD"}"""))
            .andExpect(status().isOk())
            .andReturn().response.contentAsString
        def accessToken = objectMapper.readTree(login).get("accessToken").asText()

        expect:
        mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", "Bearer " + accessToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("logged out"))

        mockMvc.perform(get("/api/v1/members/me").header("Authorization", "Bearer " + accessToken))
            .andExpect(status().isUnauthorized())
    }

    def "the CSRF endpoint is public and returns a token"() {
        expect:
        mockMvc.perform(get("/api/v1/auth/csrf"))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.headerName').value("X-XSRF-TOKEN"))
            .andExpect(jsonPath('$.token').isNotEmpty())
    }

    def "MFA can be disabled and the next login needs no code"() {
        given:
        createMember("mfaoff", Role.MEMBER, BigDecimal.ZERO)
        def token = bearer("mfaoff", "MEMBER")
        def enrolled = mockMvc.perform(post("/api/v1/auth/mfa/enroll").header("Authorization", token))
            .andExpect(status().isOk())
            .andReturn().response.contentAsString
        def secret = objectMapper.readTree(enrolled).get("secret").asText()

        and:
        mockMvc.perform(post("/api/v1/auth/mfa/activate").header("Authorization", token)
                .contentType("application/json")
                .content("""{"totpCode":"${totpService.currentCode(secret)}"}"""))
            .andExpect(status().isOk())

        expect:
        mockMvc.perform(delete("/api/v1/auth/mfa").header("Authorization", token))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("MFA disabled"))

        mockMvc.perform(post("/api/v1/auth/login")
                .contentType("application/json")
                .content("""{"username":"mfaoff","password":"$DEMO_PASSWORD"}"""))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.accessToken').isNotEmpty())
    }
}
