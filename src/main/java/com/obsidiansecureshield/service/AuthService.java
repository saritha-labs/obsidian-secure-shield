package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.MemberSecurityEvent;
import com.obsidiansecureshield.dto.LoginRequest;
import com.obsidiansecureshield.dto.TokenResponse;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.repository.MemberRepository;
import com.obsidiansecureshield.security.LoginAttemptService;
import com.obsidiansecureshield.security.TokenService;
import com.obsidiansecureshield.security.TotpService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class AuthService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttemptService;
    private final TotpService totpService;
    private final TokenService tokenService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditService auditService;

    public AuthService(MemberRepository memberRepository, PasswordEncoder passwordEncoder,
                       LoginAttemptService loginAttemptService, TotpService totpService,
                       TokenService tokenService, ApplicationEventPublisher eventPublisher,
                       AuditService auditService) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttemptService = loginAttemptService;
        this.totpService = totpService;
        this.tokenService = tokenService;
        this.eventPublisher = eventPublisher;
        this.auditService = auditService;
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        loginAttemptService.rejectIfLocked(request.username());
        Member member = memberRepository.findByUsername(request.username()).orElse(null);
        if (member == null || !passwordEncoder.matches(request.password(), member.getPasswordHash())) {
            int remaining = recordFailedLogin(request.username(), member);
            throw new ApiException(HttpStatus.UNAUTHORIZED,
                "Invalid credentials. Attempts left: " + remaining);
        }
        if (member.getStatus() != com.obsidiansecureshield.domain.MembershipStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Account is suspended");
        }
        if (member.isMfaEnabled()) {
            if (request.totpCode() == null || request.totpCode().isBlank()) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "MFA code required");
            }
            if (!totpService.verify(member.getMfaSecret(), request.totpCode())) {
                int remaining = recordFailedLogin(request.username(), member);
                throw new ApiException(HttpStatus.UNAUTHORIZED,
                    "Invalid credentials. Attempts left: " + remaining);
            }
        }
        loginAttemptService.reset(request.username());
        auditService.record("LOGIN_SUCCESS", member.getId().toString(), member.getUsername());
        return tokenService.issue(member.getUsername(), List.of(member.getRole().name()));
    }

    /**
     * Refresh-token rotation: the old refresh token is revoked when a new pair is issued.
     */
    @Transactional(readOnly = true)
    public TokenResponse refresh(String refreshToken) {
        Jwt jwt = tokenService.decodeRefreshToken(refreshToken);
        Member member = memberRepository.findByUsername(jwt.getSubject())
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unknown token subject"));
        if (member.getStatus() != com.obsidiansecureshield.domain.MembershipStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Account is suspended");
        }
        tokenService.revoke(jwt.getId());
        return tokenService.issue(member.getUsername(), List.of(member.getRole().name()));
    }

    public void logout(Jwt accessToken) {
        tokenService.revoke(accessToken.getId());
        auditService.record("LOGOUT", accessToken.getSubject(), accessToken.getSubject());
    }

    private int recordFailedLogin(String username, Member member) {
        boolean thresholdReached = loginAttemptService.recordFailure(username);
        if (thresholdReached && member != null) {
            member.suspend("LOCKOUT: too many failed login attempts");
            memberRepository.save(member);
            eventPublisher.publishEvent(new MemberSecurityEvent.MemberSuspendedEvent(
                member.getId(), "too many failed logins", Instant.now()));
        }
        auditService.record("LOGIN_FAILURE", username, username);
        return loginAttemptService.remainingAttempts(username);
    }
}
