package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.domain.MemberSecurityEvent
import com.obsidiansecureshield.domain.Role
import com.obsidiansecureshield.dto.ConsentRequest
import com.obsidiansecureshield.dto.CreateMemberRequest
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.repository.MemberRepository
import com.obsidiansecureshield.security.TotpService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import spock.lang.Specification

import java.time.LocalDate

class MemberServiceSpec extends Specification {

    private static final String HASH = "x" * 60

    private final MemberRepository memberRepository = Mock()
    private final PasswordEncoder passwordEncoder = Mock()
    private final ApplicationEventPublisher eventPublisher = Mock()
    private final AuditService auditService = Mock()
    private final TotpService totpService = Mock()

    private final MemberService service = new MemberService(memberRepository, passwordEncoder,
        eventPublisher, auditService, totpService, "Obsidian")

    private Member member(String username = "alice") {
        Member.restoreForDemo(username, HASH, "Alice Member", BigDecimal.ZERO)
    }

    private static CreateMemberRequest request(String username = "newuser", LocalDate dob = LocalDate.of(1995, 1, 1)) {
        new CreateMemberRequest(username, "Password123!", "New User", dob,
            "AB1234567", "555-010-1234", null, null)
    }

    def "create stores the member with a hashed password and publishes an event"() {
        given:
        def saved = member("newuser")

        when:
        def result = service.create(request())

        then:
        1 * memberRepository.existsByUsername("newuser") >> false
        1 * passwordEncoder.encode("Password123!") >> HASH
        1 * memberRepository.save(_) >> { Member m -> m }
        1 * eventPublisher.publishEvent({ it instanceof MemberSecurityEvent.MemberRegisteredEvent })
        result.username == "newuser"
        result.fullName == "New User"
    }

    def "create rejects a duplicate username"() {
        when:
        service.create(request())

        then:
        memberRepository.existsByUsername("newuser") >> true
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
        0 * memberRepository.save(_)
    }

    def "a minor member keeps the guardian that was supplied at registration"() {
        given:
        def req = new CreateMemberRequest("minor", "Password123!", "Mia Minor",
            LocalDate.now().minusYears(10), "CD7654321", "555-010-3333", "Mo Minor", "555-010-4444")
        Member captured = null

        when:
        service.create(req)

        then:
        memberRepository.existsByUsername("minor") >> false
        passwordEncoder.encode(_) >> HASH
        1 * memberRepository.save(_) >> { Member m -> captured = m; m }
        captured.guardianName == "Mo Minor"
        captured.guardianPhone == "+15550104444"
        captured.isMinor()
    }

    def "profile masks the PII fields"() {
        given:
        def alice = member()

        when:
        def profile = service.profile("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        profile.username() == "alice"
        profile.maskedGovernmentId() == "**0000"
        profile.maskedPhone() == "***-***-0000"
        profile.status() == "ACTIVE"
    }

    def "profile of an unknown member is 404"() {
        when:
        service.profile("ghost")

        then:
        memberRepository.findByUsername("ghost") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "listAll returns masked summaries"() {
        given:
        def alice = member()

        when:
        def list = service.listAll()

        then:
        memberRepository.findAll() >> [alice]
        list.size() == 1
        list[0].username() == "alice"
        list[0].suspended() == false
    }

    def "summary flags a suspended member"() {
        given:
        def alice = member()
        alice.suspend("fraud")

        when:
        def summary = service.summary("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        summary.suspended()
        summary.status() == "SUSPENDED"
    }

    def "consent is recorded and saved"() {
        given:
        def alice = member()

        when:
        service.recordConsent("alice", new ConsentRequest(true, false))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * memberRepository.save(alice)
        alice.marketingConsent
        !alice.analyticsConsent
    }

    def "the GDPR export contains unmasked data"() {
        given:
        def alice = member()

        when:
        def export = service.export("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        export.username() == "alice"
        export.governmentIdNumber() == "X-0000"
        export.primaryPhone() == "+15550000000"
    }

    def "MFA enrollment stages a secret and returns the otpauth URI"() {
        given:
        def alice = member()

        when:
        def enrollment = service.startMfaEnrollment("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        totpService.generateSecret() >> "NEWSECRET"
        totpService.otpauthUri("Obsidian", "alice", "NEWSECRET") >> "otpauth://totp/Obsidian:alice?secret=NEWSECRET"
        1 * memberRepository.save(alice)
        enrollment.secret() == "NEWSECRET"
        alice.mfaSecret == "NEWSECRET"
        !alice.mfaEnabled
    }

    def "a wrong TOTP code cannot activate MFA"() {
        given:
        def alice = member()
        alice.stageMfaSecret("SECRET")

        when:
        service.activateMfa("alice", "000000")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        totpService.verify("SECRET", "000000") >> false
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
        !alice.mfaEnabled
    }

    def "activating MFA without a staged secret fails"() {
        given:
        def alice = member()

        when:
        service.activateMfa("alice", "123456")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
    }

    def "a valid TOTP code activates MFA"() {
        given:
        def alice = member()
        alice.stageMfaSecret("SECRET")

        when:
        service.activateMfa("alice", "123456")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        totpService.verify("SECRET", "123456") >> true
        1 * memberRepository.save(alice)
        1 * auditService.record("MFA_ENABLED", "alice")
        alice.mfaEnabled
    }

    def "MFA can be disabled"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")

        when:
        service.disableMfa("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * memberRepository.save(alice)
        1 * auditService.record("MFA_DISABLED", "alice")
        !alice.mfaEnabled
        alice.mfaSecret == null
    }

    def "erasure anonymizes the member and publishes an event"() {
        given:
        def alice = member()

        when:
        service.erase("alice")

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * memberRepository.save(alice)
        1 * eventPublisher.publishEvent({ it instanceof MemberSecurityEvent.MemberErasedEvent })
        alice.deleted
        alice.governmentIdNumber == null
    }

    def "assignRole changes the role and audits it"() {
        given:
        def alice = member()

        when:
        service.assignRole("alice", Role.LIBRARIAN)

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * memberRepository.save(alice)
        1 * auditService.record("ROLE_CHANGED", "alice -> LIBRARIAN")
        alice.role == Role.LIBRARIAN
    }
}
