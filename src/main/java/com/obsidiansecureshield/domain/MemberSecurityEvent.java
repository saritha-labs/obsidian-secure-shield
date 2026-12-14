package com.obsidiansecureshield.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain events used for the security audit trail. They carry identifiers,
 * never PII or secrets.
 */
public sealed interface MemberSecurityEvent {

    Instant occurredAt();

    UUID memberId();

    record MemberSuspendedEvent(UUID memberId, String reason, Instant occurredAt) implements MemberSecurityEvent {
    }

    record GuardianChangedEvent(UUID memberId, Instant occurredAt) implements MemberSecurityEvent {
    }

    record FinePaidEvent(UUID memberId, String amount, String currency, Instant occurredAt)
        implements MemberSecurityEvent {
    }

    record FineRefundedEvent(UUID memberId, String amount, String currency, Instant occurredAt)
        implements MemberSecurityEvent {
    }

    record MemberErasedEvent(UUID memberId, Instant occurredAt) implements MemberSecurityEvent {
    }

    record MemberRegisteredEvent(UUID memberId, Instant occurredAt) implements MemberSecurityEvent {
    }
}
