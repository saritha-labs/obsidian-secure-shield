package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.domain.MemberSecurityEvent
import com.obsidiansecureshield.dto.LoginRequest
import com.obsidiansecureshield.dto.TokenResponse
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.repository.MemberRepository
import com.obsidiansecureshield.security.LoginAttemptService
import com.obsidiansecureshield.security.TokenService
import com.obsidiansecureshield.security.TotpService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.security.oauth2.jwt.Jwt
import spock.lang.Specification

import java.time.Instant

class AuthServiceSpec extends Specification {

    private static final String HASH = "x" * 60

    private final MemberRepository memberRepository = Mock()
    private final PasswordEncoder passwordEncoder = Mock()
    private final LoginAttemptService loginAttemptService = Mock()
    private final TotpService totpService = Mock()
    private final TokenService tokenService = Mock()
    private final ApplicationEventPublisher eventPublisher = Mock()
    private final AuditService auditService = Mock()

    private final AuthService service = new AuthService(memberRepository, passwordEncoder,
        loginAttemptService, totpService, tokenService, eventPublisher, auditService)

    private Member member(String username = "alice") {
        Member.restoreForDemo(username, HASH, "Alice", BigDecimal.ZERO)
    }

    def "a valid login issues tokens and resets the failure counter"() {
        given:
        def alice = member()
        def tokens = new TokenResponse("access", "refresh", "Bearer", 900)

        when:
        def result = service.login(new LoginRequest("alice", "pw", null))

        then:
        1 * loginAttemptService.rejectIfLocked("alice")
        1 * memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * passwordEncoder.matches("pw", HASH) >> true
        1 * loginAttemptService.reset("alice")
        1 * auditService.record("LOGIN_SUCCESS", alice.id.toString(), "alice")
        1 * tokenService.issue("alice", ["MEMBER"]) >> tokens
        result == tokens
    }

    def "an unknown user fails with 401 and counts the failure"() {
        when:
        service.login(new LoginRequest("ghost", "pw", null))

        then:
        1 * memberRepository.findByUsername("ghost") >> Optional.empty()
        1 * loginAttemptService.recordFailure("ghost") >> false
        1 * loginAttemptService.remainingAttempts("ghost") >> 2
        1 * auditService.record("LOGIN_FAILURE", "ghost", "ghost")
        0 * memberRepository.save(_)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
        ex.message.contains("Attempts left: 2")
    }

    def "a wrong password fails with 401"() {
        given:
        def alice = member()

        when:
        service.login(new LoginRequest("alice", "wrong", null))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("wrong", HASH) >> false
        loginAttemptService.recordFailure("alice") >> false
        loginAttemptService.remainingAttempts("alice") >> 2
        thrown(ApiException)
    }

    def "reaching the failure threshold suspends the member and publishes an event"() {
        given:
        def alice = member()

        when:
        service.login(new LoginRequest("alice", "wrong", null))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("wrong", HASH) >> false
        loginAttemptService.recordFailure("alice") >> true
        loginAttemptService.remainingAttempts("alice") >> 0
        1 * memberRepository.save(alice)
        1 * eventPublisher.publishEvent({ it instanceof MemberSecurityEvent.MemberSuspendedEvent })

        and:
        alice.suspensionReason.startsWith("LOCKOUT")
        thrown(ApiException)
    }

    def "a suspended account cannot log in even with the right password"() {
        given:
        def alice = member()
        alice.suspend("fraud")

        when:
        service.login(new LoginRequest("alice", "pw", null))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("pw", HASH) >> true
        def ex = thrown(ApiException)
        ex.status == HttpStatus.FORBIDDEN
        ex.message == "Account is suspended"
    }

    def "an MFA account needs a valid TOTP code"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")

        when:
        service.login(new LoginRequest("alice", "pw", null))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("pw", HASH) >> true
        def missing = thrown(ApiException)
        missing.status == HttpStatus.UNAUTHORIZED
        missing.message == "MFA code required"
    }

    def "an MFA account with a blank TOTP code is rejected"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")

        when:
        service.login(new LoginRequest("alice", "pw", "   "))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("pw", HASH) >> true
        def missing = thrown(ApiException)
        missing.status == HttpStatus.UNAUTHORIZED
        missing.message == "MFA code required"
    }

    def "a wrong TOTP code is a failed login"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")

        when:
        service.login(new LoginRequest("alice", "pw", "000000"))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("pw", HASH) >> true
        totpService.verify("SECRET", "000000") >> false
        loginAttemptService.recordFailure("alice") >> false
        loginAttemptService.remainingAttempts("alice") >> 2
        thrown(ApiException)
    }

    def "a valid TOTP code completes the login"() {
        given:
        def alice = member()
        alice.enableMfa("SECRET")
        def tokens = new TokenResponse("access", "refresh", "Bearer", 900)

        when:
        def result = service.login(new LoginRequest("alice", "pw", "123456"))

        then:
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        passwordEncoder.matches("pw", HASH) >> true
        totpService.verify("SECRET", "123456") >> true
        tokenService.issue("alice", ["MEMBER"]) >> tokens
        result.accessToken() == "access"
    }

    def "refresh rotates the token and revokes the old one"() {
        given:
        def alice = member()
        def jwt = Mock(Jwt)
        def tokens = new TokenResponse("new-access", "new-refresh", "Bearer", 900)

        when:
        def result = service.refresh("refresh-token")

        then:
        tokenService.decodeRefreshToken("refresh-token") >> jwt
        jwt.subject >> "alice"
        jwt.id >> "old-jti"
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * tokenService.revoke("old-jti")
        1 * tokenService.issue("alice", ["MEMBER"]) >> tokens
        result == tokens
    }

    def "refresh of an unknown subject fails with 401"() {
        given:
        def jwt = Mock(Jwt)

        when:
        service.refresh("refresh-token")

        then:
        tokenService.decodeRefreshToken("refresh-token") >> jwt
        jwt.subject >> "ghost"
        memberRepository.findByUsername("ghost") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.UNAUTHORIZED
    }

    def "logout revokes the access token and audits the action"() {
        given:
        def jwt = Mock(Jwt)

        when:
        service.logout(jwt)

        then:
        jwt.id >> "jti-1"
        jwt.subject >> "alice"
        1 * tokenService.revoke("jti-1")
        1 * auditService.record("LOGOUT", "alice", "alice")
    }

    def "refresh of a suspended account fails with 403"() {
        given:
        def alice = member()
        alice.suspend("fraud")
        def jwt = Mock(Jwt)

        when:
        service.refresh("refresh-token")

        then:
        tokenService.decodeRefreshToken("refresh-token") >> jwt
        jwt.subject >> "alice"
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        def ex = thrown(ApiException)
        ex.status == HttpStatus.FORBIDDEN
    }

    def "a failed login for an unknown user publishes no event"() {
        given:
        def now = Instant.now()

        when:
        service.login(new LoginRequest("ghost", "pw", null))

        then:
        memberRepository.findByUsername("ghost") >> Optional.empty()
        loginAttemptService.recordFailure("ghost") >> true
        loginAttemptService.remainingAttempts("ghost") >> 0
        0 * eventPublisher.publishEvent(_)
        0 * memberRepository.save(_)
        thrown(ApiException)
    }
}
