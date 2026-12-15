package com.obsidiansecureshield.service

import com.obsidiansecureshield.domain.Member
import com.obsidiansecureshield.domain.MemberSecurityEvent
import com.obsidiansecureshield.domain.Money
import com.obsidiansecureshield.exception.ApiException
import com.obsidiansecureshield.repository.MemberRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.dao.ConcurrencyFailureException
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import spock.lang.Specification

class PaymentServiceSpec extends Specification {

    private static final String HASH = "x" * 60

    private final PlatformTransactionManager transactionManager = Mock()
    private final MemberRepository memberRepository = Mock()
    private final ApplicationEventPublisher eventPublisher = Mock()
    private final MemberService memberService = Mock()

    private final PaymentService service = new PaymentService(transactionManager,
        memberRepository, eventPublisher, memberService)

    def "a payment reduces the debt inside a serializable transaction"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))

        when:
        def result = service.pay("alice", Money.of(new BigDecimal("4.00"), "USD"))

        then:
        transactionManager.getTransaction(_) >> new SimpleTransactionStatus()
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        1 * memberRepository.save(alice) >> alice
        1 * eventPublisher.publishEvent({ it instanceof MemberSecurityEvent.FinePaidEvent })
        memberService.toProfile(alice) >> null
        alice.outstandingFines == Money.of(new BigDecimal("6.00"), "USD")
        alice.totalFeesPaid == Money.of(new BigDecimal("4.00"), "USD")
        result == null
    }

    def "a payment for an unknown member is 404"() {
        when:
        service.pay("ghost", Money.of(BigDecimal.ONE, "USD"))

        then:
        transactionManager.getTransaction(_) >> new SimpleTransactionStatus()
        memberRepository.findByUsername("ghost") >> Optional.empty()
        def ex = thrown(ApiException)
        ex.status == HttpStatus.NOT_FOUND
    }

    def "a payment larger than the debt is rejected"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("2.00"))

        when:
        service.pay("alice", Money.of(new BigDecimal("5.00"), "USD"))

        then:
        transactionManager.getTransaction(_) >> new SimpleTransactionStatus()
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        thrown(IllegalArgumentException)
        0 * memberRepository.save(_)
    }

    def "a concurrent failure is retried and eventually succeeds"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("10.00"))

        when:
        service.pay("alice", Money.of(new BigDecimal("4.00"), "USD"))

        then:
        transactionManager.getTransaction(_) >> { new SimpleTransactionStatus() }
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        memberRepository.save(_) >>> [{ throw new ConcurrencyFailureException("boom") }, alice]
        1 * eventPublisher.publishEvent({ it instanceof MemberSecurityEvent.FinePaidEvent })
    }

    def "a payment that keeps failing with concurrency is reported as conflict"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("100.00"))

        when:
        service.pay("alice", Money.of(new BigDecimal("4.00"), "USD"))

        then:
        transactionManager.getTransaction(_) >> { new SimpleTransactionStatus() }
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        memberRepository.save(_) >> { throw new ConcurrencyFailureException("boom") }
        def ex = thrown(ApiException)
        ex.status == HttpStatus.CONFLICT
    }

    def "a generic runtime failure on the last attempt is rethrown"() {
        given:
        def alice = Member.restoreForDemo("alice", HASH, "Alice", new BigDecimal("100.00"))

        when:
        service.pay("alice", Money.of(new BigDecimal("4.00"), "USD"))

        then:
        transactionManager.getTransaction(_) >> { new SimpleTransactionStatus() }
        memberRepository.findByUsername("alice") >> Optional.of(alice)
        memberRepository.save(_) >> { throw new RuntimeException("boom") }
        thrown(RuntimeException)
    }
}
