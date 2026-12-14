package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class ComplianceFlowIT extends AbstractIT {

    def "member updates consent and exports their own data unmasked"() {
        given:
        createMember("consenter", Role.MEMBER, BigDecimal.ZERO)
        def token = bearer("consenter", "MEMBER")

        expect:
        mockMvc.perform(put("/api/v1/compliance/me/consent").header("Authorization", token)
                .contentType("application/json").content('{"marketing":true,"analytics":false}'))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("consent updated"))
            .andExpect(jsonPath('$.marketing').value("true"))

        mockMvc.perform(get("/api/v1/compliance/me/export").header("Authorization", token))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.username').value("consenter"))
            .andExpect(jsonPath('$.governmentIdNumber').value("ZZ1234567"))
            .andExpect(jsonPath('$.marketingConsent').value(true))
            .andExpect(jsonPath('$.analyticsConsent').value(false))
    }

    def "compliance routes require a signed-in subject"() {
        expect:
        mockMvc.perform(get("/api/v1/compliance/me/export"))
            .andExpect(status().isUnauthorized())

        mockMvc.perform(put("/api/v1/compliance/me/consent")
                .contentType("application/json").content('{"marketing":true,"analytics":true}'))
            .andExpect(status().isUnauthorized())
    }
}
