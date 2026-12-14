package com.obsidiansecureshield

import com.fasterxml.jackson.databind.ObjectMapper
import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.domain.Role
import com.obsidiansecureshield.repository.MemberRepository
import com.obsidiansecureshield.security.TokenService
import com.obsidiansecureshield.security.TotpService
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.ContextConfiguration
import org.springframework.test.web.reactive.server.WebTestClient
import org.springframework.test.web.servlet.MockMvc
import spock.lang.Shared
import spock.lang.Specification

import java.math.BigDecimal
import java.time.LocalDate
import java.util.List

/**
 * Base class for integration tests.
 *
 * The {@code it} profile (see application.yml) uses a dedicated in-memory H2
 * database, so the suite runs without Docker. Override the profile to point at
 * PostgreSQL or Testcontainers in CI.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@AutoConfigureWebTestClient
@ActiveProfiles("it")
@ContextConfiguration
abstract class AbstractIT extends Specification {

    static final String DEMO_PASSWORD = "DemoPass!2026"

    @Autowired
    MockMvc mockMvc

    @Autowired
    WebTestClient webTestClient

    @Autowired
    TokenService tokenService

    @Autowired
    MemberRepository memberRepository

    @Autowired
    PasswordEncoder passwordEncoder

    @Autowired
    TotpService totpService

    @Autowired
    JdbcTemplate jdbcTemplate

    @Autowired
    ObjectMapper objectMapper

    String bearer(String username, String role) {
        return "Bearer " + tokenService.issue(username, List.of(role)).accessToken()
    }

    void createMember(String username, Role role, BigDecimal fines) {
        if (memberRepository.findByUsername(username).isPresent()) {
            return
        }
        Member member = Member.register(username, passwordEncoder.encode(DEMO_PASSWORD),
            "Test " + username, LocalDate.of(1990, 1, 1), "ZZ1234567", "555-010-0000")
        member.assignRole(role)
        if (fines.signum() > 0) {
            member.chargeFine(Money.of(fines, "USD"))
        }
        memberRepository.save(member)
    }
}
