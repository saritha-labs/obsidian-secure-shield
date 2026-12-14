package com.obsidiansecureshield.config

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

    def "the auditor is 'system' when nobody is authenticated"() {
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
