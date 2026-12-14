package com.obsidiansecureshield.controller;

import com.obsidiansecureshield.dto.LoginRequest;
import com.obsidiansecureshield.dto.MfaActivateRequest;
import com.obsidiansecureshield.dto.MfaEnrollmentResponse;
import com.obsidiansecureshield.dto.RefreshRequest;
import com.obsidiansecureshield.dto.TokenResponse;
import com.obsidiansecureshield.service.AuthService;
import com.obsidiansecureshield.service.MemberService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final MemberService memberService;

    public AuthController(AuthService authService, MemberService memberService) {
        this.authService = authService;
        this.memberService = memberService;
    }

    /**
     * Stateless login: returns a short-lived access token and a refresh token.
     * Add "totpCode" when MFA is enabled on the account.
     */
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    public Map<String, String> logout(@AuthenticationPrincipal Jwt jwt) {
        authService.logout(jwt);
        return Map.of("status", "logged out");
    }

    /**
     * Issues the CSRF cookie/token for the cookie-based session demo.
     */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @PostMapping("/mfa/enroll")
    public MfaEnrollmentResponse enrollMfa(@AuthenticationPrincipal Jwt jwt) {
        return memberService.startMfaEnrollment(jwt.getSubject());
    }

    @PostMapping("/mfa/activate")
    public ResponseEntity<Map<String, String>> activateMfa(@AuthenticationPrincipal Jwt jwt,
                                                           @Valid @RequestBody MfaActivateRequest request) {
        memberService.activateMfa(jwt.getSubject(), request.totpCode());
        return ResponseEntity.ok(Map.of("status", "MFA enabled"));
    }

    @DeleteMapping("/mfa")
    public ResponseEntity<Map<String, String>> disableMfa(@AuthenticationPrincipal Jwt jwt) {
        memberService.disableMfa(jwt.getSubject());
        return ResponseEntity.ok(Map.of("status", "MFA disabled"));
    }
}
