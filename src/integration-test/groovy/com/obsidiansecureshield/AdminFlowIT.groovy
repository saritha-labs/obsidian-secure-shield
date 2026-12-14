package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role

import static org.hamcrest.Matchers.hasItem
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class AdminFlowIT extends AbstractIT {

    def "admin changes a role, reads the audit trail and the security posture"() {
        given:
        createMember("promoted", Role.MEMBER, BigDecimal.ZERO)

        expect:
        mockMvc.perform(put("/api/v1/admin/members/promoted/role")
                .param("role", "LIBRARIAN")
                .header("Authorization", bearer("admin", "ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.username').value("promoted"))
            .andExpect(jsonPath('$.role').value("LIBRARIAN"))

        mockMvc.perform(get("/api/v1/admin/audit")
                .param("limit", "20")
                .header("Authorization", bearer("admin", "ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$[*].action', hasItem("ROLE_CHANGED")))

        mockMvc.perform(get("/api/v1/admin/security-posture")
                .header("Authorization", bearer("admin", "ADMIN")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.piiEncryption').value("AES-256-GCM at rest"))
            .andExpect(jsonPath('$.actuatorExposure').value("health,info,prometheus,metrics"))
    }

    def "admin routes reject members and anonymous callers"() {
        expect:
        mockMvc.perform(get("/api/v1/admin/audit")
                .header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isForbidden())

        mockMvc.perform(get("/api/v1/admin/security-posture"))
            .andExpect(status().isUnauthorized())
    }
}
