package com.obsidiansecureshield.config

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.repository.BookCopyRepository
import com.obsidiansecureshield.repository.MemberRepository
import com.obsidiansecureshield.security.FieldEncryptor
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.web.reactive.function.client.WebClient
import spock.lang.Specification

import java.nio.charset.StandardCharsets

class ConfigLayerSpec extends Specification {

    private static final String HASH = "x" * 60
    private static final String KEY_B64 =
        Base64.encoder.encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8))

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    def "shared state cleanup purges expired rows and logs when any removed"() {
        given:
        def jdbc = Mock(org.springframework.jdbc.core.JdbcTemplate)
        jdbc.update(_, _) >> 2
        def cleanup = new SharedStateCleanup(jdbc)

        when:
        cleanup.purgeExpired()

        then:
        1 * jdbc.update(_, _)
    }

    def "shared state cleanup does nothing when no rows expired"() {
        given:
        def jdbc = Mock(org.springframework.jdbc.core.JdbcTemplate)
        jdbc.update(_, _) >> 0
        def cleanup = new SharedStateCleanup(jdbc)

        when:
        cleanup.purgeExpired()

        then:
        notThrown(Exception)
    }

    def "the auditor is 'system' when nobody is authenticated"() {
        when:
        def auditor = new AuditingConfig().auditorProvider().getCurrentAuditor()

        then:
        auditor == Optional.of("system")
    }

    def "the auditor is 'system' when authentication is not authenticated"() {
        given:
        SecurityContextHolder.context.authentication =
            new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("librarian", null)

        when:
        def auditor = new AuditingConfig().auditorProvider().getCurrentAuditor()

        then:
        auditor == Optional.of("system")
    }

    def "the auditor is the authenticated principal"() {
        given:
        SecurityContextHolder.context.authentication =
            UsernamePasswordAuthenticationToken.authenticated("librarian", null, [])

        when:
        def auditor = new AuditingConfig().auditorProvider().getCurrentAuditor()

        then:
        auditor == Optional.of("librarian")
    }

    def "the WebClient bean is built from the injected builder"() {
        when:
        def client = new WebClientConfig().webClient(WebClient.builder())

        then:
        client != null
    }

    def "csrf protection only applies to state-changing session calls"() {
        given:
        def safeGet = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/session/login")
        def safeHead = new org.springframework.mock.web.MockHttpServletRequest("HEAD", "/api/v1/session/login")
        def safeTrace = new org.springframework.mock.web.MockHttpServletRequest("TRACE", "/api/v1/session/login")
        def safeOptions = new org.springframework.mock.web.MockHttpServletRequest("OPTIONS", "/api/v1/session/login")
        def stateChanging = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/v1/session/login")
        def other = new org.springframework.mock.web.MockHttpServletRequest("POST", "/api/v1/members")

        expect:
        !SecurityConfig.isCsrfProtected(safeGet)
        !SecurityConfig.isCsrfProtected(safeHead)
        !SecurityConfig.isCsrfProtected(safeTrace)
        !SecurityConfig.isCsrfProtected(safeOptions)
        SecurityConfig.isCsrfProtected(stateChanging)
        !SecurityConfig.isCsrfProtected(other)
    }

    def "user details service loads an active member"() {
        given:
        def members = Mock(MemberRepository)
        def member = Member.restoreForDemo("alice", HASH, "Alice", BigDecimal.ZERO)
        members.findByUsername("alice") >> Optional.of(member)
        def uds = new SecurityConfig().userDetailsService(members)

        when:
        def user = uds.loadUserByUsername("alice")

        then:
        user.username == "alice"
        user.enabled
    }

    def "user details service rejects an unknown member"() {
        given:
        def members = Mock(MemberRepository)
        members.findByUsername("ghost") >> Optional.empty()
        def uds = new SecurityConfig().userDetailsService(members)

        when:
        uds.loadUserByUsername("ghost")

        then:
        thrown(org.springframework.security.core.userdetails.UsernameNotFoundException)
    }

    def "user details service marks a suspended member as disabled"() {
        given:
        def members = Mock(MemberRepository)
        def member = Member.restoreForDemo("alice", HASH, "Alice", BigDecimal.ZERO)
        member.suspend("fraud")
        members.findByUsername("alice") >> Optional.of(member)
        def uds = new SecurityConfig().userDetailsService(members)

        when:
        def user = uds.loadUserByUsername("alice")

        then:
!user.enabled
    }

    def "writeProblem swallows an IOException from a committed response"() {
        given:
        def response = Mock(jakarta.servlet.http.HttpServletResponse)
        response.getOutputStream() >> { throw new java.io.IOException("committed") }
        def mapper = new com.fasterxml.jackson.databind.ObjectMapper()

        when:
        SecurityConfig.writeProblem(response, mapper, 401, "Unauthorized", "msg", "/x")

        then:
        notThrown(Exception)
    }

    def "the PII key from configuration configures the field encryptor"() {
        given:
        def config = new PiiEncryptionConfig()
        config.piiKey = KEY_B64

        when:
        config.init()

        then:
        FieldEncryptor.isConfigured()
        FieldEncryptor.decrypt(FieldEncryptor.encrypt("AB1234567")) == "AB1234567"
    }

    def "a short PII key fails at startup"() {
        given:
        def config = new PiiEncryptionConfig()
        config.piiKey = Base64.encoder.encodeToString(new byte[16])

        when:
        config.init()

        then:
        thrown(IllegalStateException)
    }

    def "the demo seeder does nothing when members already exist"() {
        given:
        def members = Mock(MemberRepository)
        def copies = Mock(BookCopyRepository)
        def encoder = Mock(PasswordEncoder)
        members.count() >> 5L

        when:
        new DemoDataSeeder().seedDemoData(members, copies, encoder).run()

        then:
        0 * members.save(_)
        0 * copies.save(_)
    }

    def "the demo seeder creates the demo staff, members and copies"() {
        given:
        def members = Mock(MemberRepository)
        def copies = Mock(BookCopyRepository)
        def encoder = Mock(PasswordEncoder)
        members.count() >> 0L

        when:
        new DemoDataSeeder().seedDemoData(members, copies, encoder).run()

        then:
        encoder.encode(_) >> HASH
        5 * members.save(_) >> { it[0] }
        3 * copies.save(_) >> { it[0] }
    }
}
