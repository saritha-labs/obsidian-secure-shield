package com.obsidiansecureshield.controller

import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.domain.Role
import com.obsidiansecureshield.dto.AuditEntry
import com.obsidiansecureshield.dto.CheckoutRequest
import com.obsidiansecureshield.dto.ConsentRequest
import com.obsidiansecureshield.dto.CreateMemberRequest
import com.obsidiansecureshield.dto.LoginRequest
import com.obsidiansecureshield.dto.LoanResponse
import com.obsidiansecureshield.dto.MemberProfileResponse
import com.obsidiansecureshield.dto.MfaActivateRequest
import com.obsidiansecureshield.dto.MfaEnrollmentResponse
import com.obsidiansecureshield.dto.PaymentRequest
import com.obsidiansecureshield.dto.RefreshRequest
import com.obsidiansecureshield.dto.TokenResponse
import com.obsidiansecureshield.security.TotpService
import com.obsidiansecureshield.service.AuditService
import com.obsidiansecureshield.service.AuthService
import com.obsidiansecureshield.service.LoanService
import com.obsidiansecureshield.service.MemberService
import com.obsidiansecureshield.service.PaymentService
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.AuthenticationManager
import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.web.context.SecurityContextRepository
import org.springframework.security.web.csrf.CsrfToken
import spock.lang.Specification

import java.time.Instant
import java.time.LocalDate

/**
 * Unit tests for the controller layer. Controllers are called directly with mock
 * collaborators, so every path is checked without a web context.
 */
class ControllerLayerSpec extends Specification {

    private final AuthService authService = Mock()
    private final MemberService memberService = Mock()
    private final PaymentService paymentService = Mock()
    private final LoanService loanService = Mock()
    private final AuditService auditService = Mock()
    private final AuthenticationManager authenticationManager = Mock()
    private final SecurityContextRepository securityContextRepository = Mock()

    private final AuthController authController = new AuthController(authService, memberService)
    private final AdminController adminController = new AdminController(auditService, memberService)
    private final ComplianceController complianceController = new ComplianceController(memberService)
    private final LoanController loanController = new LoanController(loanService)
    private final MemberController memberController =
        new MemberController(memberService, paymentService, loanService)
    private final MemberControllerV2 memberControllerV2 = new MemberControllerV2(memberService)
    private final ServiceController serviceController = new ServiceController()
    private final SessionController sessionController =
        new SessionController(authenticationManager, securityContextRepository)

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    private Authentication authentication(String name, String... roles) {
        def auth = Mock(Authentication)
        auth.getName() >> name
        auth.getAuthorities() >> roles.collect { new SimpleGrantedAuthority(it) }
        auth
    }

    private static MemberProfileResponse profile(String username = "alice") {
        new MemberProfileResponse(username, "Alice Member", "*****4567", "***-***-1234",
            "ACTIVE", "0.00 USD", false, false, null)
    }

    def "auth controller delegates login, refresh and logout"() {
        given:
        def tokens = new TokenResponse("access", "refresh", "Bearer", 900)
        def jwt = Mock(Jwt)

        when:
        def login = authController.login(new LoginRequest("alice", "pw", null))
        def refresh = authController.refresh(new RefreshRequest("refresh-token"))
        def logout = authController.logout(jwt)

        then:
        authService.login(_) >> tokens
        authService.refresh("refresh-token") >> tokens
        1 * authService.logout(jwt)
        login == tokens
        refresh == tokens
        logout == [status: "logged out"]
    }

    def "auth controller exposes the CSRF token"() {
        given:
        def token = Mock(CsrfToken)
        token.getHeaderName() >> "X-XSRF-TOKEN"
        token.getToken() >> "csrf-value"

        when:
        def result = authController.csrf(token)

        then:
        result == [headerName: "X-XSRF-TOKEN", token: "csrf-value"]
    }

    def "auth controller delegates MFA enrollment, activation and removal"() {
        given:
        def jwt = Mock(Jwt)
        def enrollment = new MfaEnrollmentResponse("SECRET", "otpauth://totp/x")

        when:
        def enroll = authController.enrollMfa(jwt)
        def activate = authController.activateMfa(jwt, new MfaActivateRequest("123456"))
        def disable = authController.disableMfa(jwt)

        then:
        jwt.subject >> "alice"
        memberService.startMfaEnrollment("alice") >> enrollment
        1 * memberService.activateMfa("alice", "123456")
        1 * memberService.disableMfa("alice")
        enroll == enrollment
        activate.statusCode == HttpStatus.OK
        disable.body == [status: "MFA disabled"]
    }

    def "member controller returns the caller profile and loans"() {
        given:
        def auth = authentication("alice", "ROLE_MEMBER")
        def loans = [new LoanResponse(UUID.randomUUID(), "Book", Instant.now(), LocalDate.now(), false)]

        when:
        def me = memberController.me(auth)
        def myLoans = memberController.myLoans(auth)

        then:
        memberService.profile("alice") >> profile()
        loanService.loansOf("alice") >> loans
        me.username() == "alice"
        myLoans == loans
    }

    def "member controller looks up a profile and lists members"() {
        given:
        def summaries = []

        when:
        def byName = memberController.byUsername("alice")
        def list = memberController.list()

        then:
        memberService.profile("alice") >> profile()
        memberService.listAll() >> summaries
        byName.username() == "alice"
        list == summaries
    }

    def "member controller creates a member with 201"() {
        given:
        def req = new CreateMemberRequest("newuser", "Password123!", "New User",
            LocalDate.of(1995, 1, 1), "AB1234567", "555-010-1234", null, null)

        when:
        def response = memberController.create(req)

        then:
        memberService.create(req) >> profile("newuser")
        response.statusCode == HttpStatus.CREATED
        response.body.username() == "newuser"
    }

    def "member controller pays a fine through the payment service"() {
        given:
        def req = new PaymentRequest(new BigDecimal("4.00"), "USD")

        when:
        def result = memberController.payFine("alice", req)

        then:
        1 * paymentService.pay("alice", Money.of(new BigDecimal("4.00"), "USD")) >> profile()
        result.username() == "alice"
    }

    def "member controller erases a member with 204"() {
        when:
        def response = memberController.erase("alice")

        then:
        1 * memberService.erase("alice")
        response.statusCode == HttpStatus.NO_CONTENT
    }

    def "member controller v2 serves the profile"() {
        when:
        def result = memberControllerV2.me(authentication("alice", "ROLE_MEMBER"))

        then:
        memberService.profile("alice") >> profile()
        result.username() == "alice"
    }

    def "compliance controller acts only on the token subject"() {
        given:
        def auth = authentication("alice", "ROLE_MEMBER")

        when:
        def consent = complianceController.consent(auth, new ConsentRequest(true, false))
        def erase = complianceController.erase(auth)

        then:
        1 * memberService.recordConsent("alice", { it.marketing() && !it.analytics() })
        1 * memberService.erase("alice")
        consent == [status: "consent updated", marketing: "true", analytics: "false"]
        erase.statusCode == HttpStatus.OK
    }

    def "compliance controller exports the data subject data"() {
        given:
        def auth = authentication("alice", "ROLE_MEMBER")

        when:
        def result = complianceController.export(auth)

        then:
        1 * memberService.export("alice") >> null
        result == null
    }

    def "loan controller creates a loan with 201 and checks staff on return"() {
        given:
        def req = new CheckoutRequest("alice", UUID.randomUUID())
        def loan = new LoanResponse(UUID.randomUUID(), "Book", Instant.now(), LocalDate.now(), false)

        when:
        def created = loanController.checkout(req)
        def returned = loanController.returnCopy(loan.id(), authentication("alice", "ROLE_MEMBER"))

        then:
        loanService.checkout("alice", req.copyId()) >> loan
        1 * loanService.returnCopy(loan.id(), "alice", false) >> loan
        created.statusCode == HttpStatus.CREATED
        created.body == loan
        returned == loan
    }

    def "loan controller marks librarians as staff on return"() {
        given:
        def id = UUID.randomUUID()
        def loan = new LoanResponse(id, "Book", Instant.now(), LocalDate.now(), true)

        when:
        def result = loanController.returnCopy(id, authentication("librarian", "ROLE_LIBRARIAN"))

        then:
        1 * loanService.returnCopy(id, "librarian", true) >> loan
        result.returned()
    }

    def "loan controller marks admins as staff on return"() {
        given:
        def id = UUID.randomUUID()
        def loan = new LoanResponse(id, "Book", Instant.now(), LocalDate.now(), true)

        when:
        def result = loanController.returnCopy(id, authentication("admin", "ROLE_ADMIN"))

        then:
        1 * loanService.returnCopy(id, "admin", true) >> loan
        result.returned()
    }

    def "admin controller clamps the audit limit"() {
        given:
        def entries = [new AuditEntry(Instant.now(), "corr", "admin", "LOGIN", "admin")]

        when:
        def result = adminController.audit(500)

        then:
        1 * auditService.recent(200) >> entries
        result == entries
    }

    def "admin controller changes a role"() {
        when:
        def result = adminController.changeRole("alice", Role.LIBRARIAN)

        then:
        1 * memberService.assignRole("alice", Role.LIBRARIAN)
        result == [username: "alice", role: "LIBRARIAN"]
    }

    def "admin controller reports the live security posture"() {
        when:
        def posture = adminController.securityPosture()

        then:
        posture.keySet().containsAll(["jwt", "mfa", "rateLimit", "piiEncryption", "csrf"])
    }

    def "service controller returns the service principal"() {
        when:
        def result = serviceController.ping(authentication("service:clientA", "ROLE_SERVICE"))

        then:
        result == [status: "ok", service: "service:clientA"]
    }

    def "session controller logs in, reports the session and logs out"() {
        given:
        def auth = authentication("alice", "ROLE_ADMIN")
        def request = new MockHttpServletRequest()
        def response = new MockHttpServletResponse()

        when:
        def login = sessionController.login(new LoginRequest("alice", "pw", null), request, response)

        then:
        authenticationManager.authenticate(_) >> auth
        1 * securityContextRepository.saveContext(_, request, response)
        login == [username: "alice", roles: ["ROLE_ADMIN"]]

        when:
        def me = sessionController.me(auth)
        def logout = sessionController.logout(request)

        then:
        me == [username: "alice", roles: ["ROLE_ADMIN"]]
        logout.statusCode == HttpStatus.OK
        logout.body == [status: "session ended"]
    }

    def "session controller invalidates an existing session on logout"() {
        given:
        def request = new MockHttpServletRequest()
        def session = request.getSession(true)

        when:
        sessionController.logout(request)

        then:
        session.isInvalid()
    }
}
