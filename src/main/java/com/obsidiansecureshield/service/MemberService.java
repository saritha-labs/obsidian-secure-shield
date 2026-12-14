package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.MemberSecurityEvent;
import com.obsidiansecureshield.domain.Role;
import com.obsidiansecureshield.dto.ConsentRequest;
import com.obsidiansecureshield.dto.CreateMemberRequest;
import com.obsidiansecureshield.dto.GdprExportResponse;
import com.obsidiansecureshield.dto.MemberProfileResponse;
import com.obsidiansecureshield.dto.MemberSummaryResponse;
import com.obsidiansecureshield.dto.MfaEnrollmentResponse;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.repository.MemberRepository;
import com.obsidiansecureshield.security.Masking;
import com.obsidiansecureshield.security.TotpService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
public class MemberService {

    private final MemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditService auditService;
    private final TotpService totpService;
    private final String mfaIssuer;

    public MemberService(MemberRepository memberRepository, PasswordEncoder passwordEncoder,
                         ApplicationEventPublisher eventPublisher, AuditService auditService,
                         TotpService totpService,
                         @Value("${shield.mfa.issuer}") String mfaIssuer) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.auditService = auditService;
        this.totpService = totpService;
        this.mfaIssuer = mfaIssuer;
    }

    @Transactional
    public MemberProfileResponse create(CreateMemberRequest request) {
        if (memberRepository.existsByUsername(request.username())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username already exists");
        }
        Member member = Member.register(
            request.username(),
            passwordEncoder.encode(request.password()),
            request.fullName(),
            request.dateOfBirth(),
            request.governmentIdNumber(),
            request.primaryPhone());
        if (member.isMinor(LocalDate.now())) {
            member.registerGuardian(request.guardianName(), request.guardianPhone());
        }
        Member saved = memberRepository.save(member);
        eventPublisher.publishEvent(new MemberSecurityEvent.MemberRegisteredEvent(saved.getId(), Instant.now()));
        return toProfile(saved);
    }

    @Transactional(readOnly = true)
    public MemberProfileResponse profile(String username) {
        return toProfile(requireMember(username));
    }

    @Transactional(readOnly = true)
    public List<MemberSummaryResponse> listAll() {
        return memberRepository.findAll().stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public MemberSummaryResponse summary(String username) {
        return toSummary(requireMember(username));
    }

    @Transactional
    public void recordConsent(String username, ConsentRequest consent) {
        Member member = requireMember(username);
        member.recordConsent(consent.marketing(), consent.analytics());
        memberRepository.save(member);
    }

    /**
     * GDPR subject access request: full, unmasked PII for the data subject.
     */
    @Transactional(readOnly = true)
    public GdprExportResponse export(String username) {
        Member member = requireMember(username);
        return new GdprExportResponse(
            member.getUsername(),
            member.getFullName(),
            member.getDateOfBirth(),
            member.getGovernmentIdNumber(),
            member.getPrimaryPhone(),
            member.getAccessibilityNotes(),
            member.getGuardianName(),
            member.getGuardianPhone(),
            member.isMarketingConsent(),
            member.isAnalyticsConsent(),
            member.getOutstandingFines().toString(),
            Instant.now().toString());
    }

    @Transactional
    public MfaEnrollmentResponse startMfaEnrollment(String username) {
        Member member = requireMember(username);
        String secret = totpService.generateSecret();
        member.stageMfaSecret(secret);
        memberRepository.save(member);
        return new MfaEnrollmentResponse(secret,
            totpService.otpauthUri(mfaIssuer, member.getUsername(), secret));
    }

    @Transactional
    public void activateMfa(String username, String totpCode) {
        Member member = requireMember(username);
        if (member.getMfaSecret() == null || !totpService.verify(member.getMfaSecret(), totpCode)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid MFA code");
        }
        member.enableMfa(member.getMfaSecret());
        memberRepository.save(member);
        auditService.record("MFA_ENABLED", username);
    }

    @Transactional
    public void disableMfa(String username) {
        Member member = requireMember(username);
        member.disableMfa();
        memberRepository.save(member);
        auditService.record("MFA_DISABLED", username);
    }

    @Transactional
    public void erase(String username) {
        Member member = requireMember(username);
        member.anonymizeForErasure();
        memberRepository.save(member);
        eventPublisher.publishEvent(new MemberSecurityEvent.MemberErasedEvent(member.getId(), Instant.now()));
    }

    @Transactional
    public void assignRole(String username, Role role) {
        Member member = requireMember(username);
        member.assignRole(role);
        memberRepository.save(member);
        auditService.record("ROLE_CHANGED", username + " -> " + role);
    }

    public Member requireMember(String username) {
        return memberRepository.findByUsername(username)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
    }

    public MemberProfileResponse toProfile(Member member) {
        return new MemberProfileResponse(
            member.getUsername(),
            member.getFullName(),
            Masking.maskGovernmentId(member.getGovernmentIdNumber()),
            Masking.maskPhone(member.getPrimaryPhone()),
            member.getStatus().name(),
            member.getOutstandingFines().toString(),
            member.isMinor(),
            member.isMfaEnabled(),
            member.getGuardianName());
    }

    public MemberSummaryResponse toSummary(Member member) {
        return new MemberSummaryResponse(
            member.getUsername(),
            member.getFullName(),
            member.getStatus().name(),
            Masking.maskPhone(member.getPrimaryPhone()),
            member.getOutstandingFines().toString(),
            member.getStatus() == com.obsidiansecureshield.domain.MembershipStatus.SUSPENDED);
    }
}
