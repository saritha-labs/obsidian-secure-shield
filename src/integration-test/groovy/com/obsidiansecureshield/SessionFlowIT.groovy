package com.obsidiansecureshield

import org.springframework.mock.web.MockHttpSession

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

class SessionFlowIT extends AbstractIT {

    def "session logout ends the session and the cookie no longer authenticates"() {
        given:
        def body = """{"username":"alice","password":"$DEMO_PASSWORD"}"""
        def login = mockMvc.perform(post("/api/v1/session/login")
                .with(csrf())
                .contentType("application/json").content(body))
            .andExpect(status().isOk())
            .andReturn()
        def session = (MockHttpSession) login.request.getSession(false)

        expect:
        mockMvc.perform(post("/api/v1/session/logout").session(session).with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath('$.status').value("session ended"))

        session.isInvalid()

        mockMvc.perform(get("/api/v1/session/me"))
            .andExpect(status().isUnauthorized())
    }
}
