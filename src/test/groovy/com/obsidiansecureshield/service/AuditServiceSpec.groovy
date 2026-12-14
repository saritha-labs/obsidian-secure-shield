package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.AuditEvent
import com.obsidiansecureshield.domain.MemberSecurityEvent
import com.obsidiansecureshield.repository.AuditEventRepository
import org.slf4j.MDC
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import spock.lang.Specification

import java.time.Instant

class AuditServiceSpec extends Specification {

    private final List<AuditEvent> saved = []
    private final AuditEventRepository repository = Mock()
    private final AuditService service = new AuditService(repository)

    def setup() {
        repository.save(_) >> { args -> saved.add(0, args[0]); args[0] }
        repository.findAllByOrderByOccurredAtDesc(_) >> { args -> saved.take(args[0].pageSize) }
    }

    def cleanup() {
        SecurityContextHolder.clearContext()
        MDC.clear()
    }

    def "an explicit actor is recorded with the correlation id"() {
        given:
        MDC.put("correlationId", "corr-12345678")

        when:
        service.record("LOGIN_SUCCESS", "alice", "alice")

        then:
        saved.size() == 1
        def entry = service.recent(10).first()
        entry.action() == "LOGIN_SUCCESS"
        entry.actor() == "alice"
        entry.target() == "alice"
        entry.correlationId() == "corr-12345678"
    }

    def "the actor comes from the security context when it is not given"() {
        given:
        SecurityContextHolder.context.authentication =
            UsernamePasswordAuthenticationToken.authenticated("bob", null, [])

        when:
        service.record("ROLE_CHANGED", "alice")

        then:
        service.recent(1).first().actor() == "bob"
    }

    def "no security context means an anonymous actor"() {
        when:
        service.record("LOGIN_FAILURE", "ghost")

        then:
        service.recent(1).first().actor() == "anonymous"
    }

    def "recent honours the limit and returns the newest first"() {
        when:
        service.record("A", "1", "x")
        service.record("B", "2", "x")

        then:
        service.recent(1).size() == 1
        service.recent(1).first().action() == "B"
        service.recent(50).size() == 2
    }

    def "an oversized limit is capped before it reaches the database"() {
        when:
        service.recent(5000)

        then:
        1 * repository.findAllByOrderByOccurredAtDesc({ it.pageSize == 200 }) >> []
    }

    def "domain events become audit entries without PII"() {
        given:
        def event = new MemberSecurityEvent.FinePaidEvent(UUID.randomUUID(), "4.00", "USD", Instant.now())

        when:
        service.onMemberEvent(event)

        then:
        def entry = service.recent(1).first()
        entry.action() == "FinePaidEvent"
        entry.target().contains("amount=4.00 USD")
    }

    def "every event type is described"() {
        given:
        def id = UUID.randomUUID()
        def now = Instant.now()

        when:
        service.onMemberEvent(new MemberSecurityEvent.MemberSuspendedEvent(id, "fraud", now))
        service.onMemberEvent(new MemberSecurityEvent.GuardianChangedEvent(id, now))
        service.onMemberEvent(new MemberSecurityEvent.MemberErasedEvent(id, now))
        service.onMemberEvent(new MemberSecurityEvent.MemberRegisteredEvent(id, now))
        service.onMemberEvent(new MemberSecurityEvent.FineRefundedEvent(id, "2.00", "USD", now))

        then:
        def targets = service.recent(5)*.target()
        targets.any { it.contains("reason=fraud") }
        targets.any { it.contains("guardian updated") }
        targets.any { it.contains("GDPR erasure") }
        targets.any { it.contains("registered") }
        targets.any { it.contains("refund=2.00 USD") }
    }
}
