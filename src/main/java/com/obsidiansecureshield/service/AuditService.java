package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.AuditEvent;
import com.obsidiansecureshield.domain.MemberSecurityEvent;
import com.obsidiansecureshield.dto.AuditEntry;
import com.obsidiansecureshield.repository.AuditEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Security audit trail, persisted so a restart or a second instance cannot lose
 * an entry, and shipped to the log for the SIEM. Only identifiers are written —
 * never PII, passwords or tokens.
 */
@Service
@Slf4j
public class AuditService {

    private static final int MAX_LIMIT = 200;

    private final AuditEventRepository auditEventRepository;

    public AuditService(AuditEventRepository auditEventRepository) {
        this.auditEventRepository = auditEventRepository;
    }

    @EventListener
    public void onMemberEvent(MemberSecurityEvent event) {
        String action = event.getClass().getSimpleName();
        record(action, event.memberId().toString() + " | " + describe(event));
    }

    public void record(String action, String target) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        record(action, target, authentication == null ? null : authentication.getName());
    }

    /**
     * @param explicitActor used when no security context exists yet (login/logout),
     *                      so the audit trail still names the real subject
     */
    public void record(String action, String target, String explicitActor) {
        String actor = explicitActor == null ? "anonymous" : explicitActor;
        String correlationId = MDC.get("correlationId");
        auditEventRepository.save(new AuditEvent(Instant.now(), correlationId, actor, action, target));
        L.atInfo()
            .addKeyValue("auditAction", action)
            .addKeyValue("actor", actor)
            .addKeyValue("target", target)
            .log("security audit event");
    }

    public List<AuditEntry> recent(int limit) {
        int bounded = Math.max(1, Math.min(limit, MAX_LIMIT));
        return auditEventRepository.findAllByOrderByOccurredAtDesc(PageRequest.of(0, bounded))
            .stream()
            .map(event -> new AuditEntry(event.getOccurredAt(), event.getCorrelationId(),
                event.getActor(), event.getAction(), event.getTarget()))
            .toList();
    }

    private String describe(MemberSecurityEvent event) {
        return switch (event) {
            case MemberSecurityEvent.MemberSuspendedEvent e -> "reason=" + e.reason();
            case MemberSecurityEvent.FinePaidEvent e -> "amount=" + e.amount() + " " + e.currency();
            case MemberSecurityEvent.FineRefundedEvent e -> "refund=" + e.amount() + " " + e.currency();
            case MemberSecurityEvent.GuardianChangedEvent ignored -> "guardian updated";
            case MemberSecurityEvent.MemberErasedEvent ignored -> "GDPR erasure";
            case MemberSecurityEvent.MemberRegisteredEvent ignored -> "registered";
        };
    }
}
