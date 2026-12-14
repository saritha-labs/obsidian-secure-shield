package com.obsidiansecureshield

import com.obsidiansecureshield.domain.Role

import static org.hamcrest.Matchers.endsWith
import static org.hamcrest.Matchers.hasSize
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class MemberFlowIT extends AbstractIT {

    def "admin creates a member over HTTP and the new member reads their masked profile"() {
        given:
        def body = '''{"username":"newbie01","password":"StrongPass!2026","fullName":"New Bie",
            "dateOfBirth":"1990-02-03","governmentIdNumber":"QQ1122334","primaryPhone":"555-010-9090"}'''

        expect:
        mockMvc.perform(post("/api/v1/members")
                .header("Authorization", bearer("admin", "ADMIN"))
                .contentType("application/json").content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath('$.username').value("newbie01"))
            .andExpect(jsonPath('$.passwordHash').doesNotExist())

        mockMvc.perform(get("/api/v1/members/newbie01")
                .header("Authorization", bearer("newbie01", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.maskedGovernmentId').value(endsWith("2334")))
    }

    def "member creation validates the body and requires the admin role"() {
        given:
        def weak = '''{"username":"weakpass","password":"short","fullName":"Weak Pass",
            "dateOfBirth":"1990-02-03","governmentIdNumber":"QQ1122334","primaryPhone":"555-010-9090"}'''
        def valid = '''{"username":"sneaky01","password":"StrongPass!2026","fullName":"Sneaky One",
            "dateOfBirth":"1990-02-03","governmentIdNumber":"QQ1122334","primaryPhone":"555-010-9090"}'''

        expect:
        mockMvc.perform(post("/api/v1/members")
                .header("Authorization", bearer("admin", "ADMIN"))
                .contentType("application/json").content(weak))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath('$.fieldErrors.password').exists())

        mockMvc.perform(post("/api/v1/members")
                .header("Authorization", bearer("alice", "MEMBER"))
                .contentType("application/json").content(valid))
            .andExpect(status().isForbidden())
    }

    def "admin erases a member and the profile is no longer visible"() {
        given:
        createMember("erasetarget", Role.MEMBER, BigDecimal.ZERO)
        createMember("victim01", Role.MEMBER, BigDecimal.ZERO)

        expect:
        mockMvc.perform(delete("/api/v1/members/victim01")
                .header("Authorization", bearer("alice", "MEMBER")))
            .andExpect(status().isForbidden())

        mockMvc.perform(delete("/api/v1/members/erasetarget")
                .header("Authorization", bearer("admin", "ADMIN")))
            .andExpect(status().isNoContent())

        mockMvc.perform(get("/api/v1/members/erasetarget")
                .header("Authorization", bearer("admin", "ADMIN")))
            .andExpect(status().isNotFound())
    }

    def "a member can erase their own account"() {
        given:
        createMember("selferase", Role.MEMBER, BigDecimal.ZERO)
        def token = bearer("selferase", "MEMBER")

        expect:
        mockMvc.perform(delete("/api/v1/members/selferase").header("Authorization", token))
            .andExpect(status().isNoContent())

        mockMvc.perform(get("/api/v1/members/me").header("Authorization", token))
            .andExpect(status().isNotFound())
    }

    def "a member with no loans gets an empty loan list"() {
        given:
        createMember("loanless", Role.MEMBER, BigDecimal.ZERO)

        expect:
        mockMvc.perform(get("/api/v1/members/me/loans")
                .header("Authorization", bearer("loanless", "MEMBER")))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$').isArray())
            .andExpect(jsonPath('$', hasSize(0)))
    }
}
