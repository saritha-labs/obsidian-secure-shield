package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.MemberSecurityEvent;
import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.dto.MemberProfileResponse;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.repository.MemberRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.function.Supplier;

/**
 * Fine payments run in a SERIALIZABLE transaction with a retry loop, so two
 * concurrent payments cannot double-spend or drive the balance negative.
 * A check-then-act bug would be a TOCTOU hole; here the domain check and the
 * update happen in one transaction.
 */
@Service
public class PaymentService {

    private static final int MAX_ATTEMPTS = 3;

    private final TransactionTemplate transactionTemplate;
    private final MemberRepository memberRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final MemberService memberService;

    public PaymentService(PlatformTransactionManager transactionManager,
                          MemberRepository memberRepository,
                          ApplicationEventPublisher eventPublisher,
                          MemberService memberService) {
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        this.memberRepository = memberRepository;
        this.eventPublisher = eventPublisher;
        this.memberService = memberService;
    }

    public MemberProfileResponse pay(String username, Money amount) {
        return withRetry(() -> doPay(username, amount));
    }

    /**
     * A refund puts the money back on the member's debt. It uses the same
     * serializable transaction and retry, so a refund and a payment cannot race.
     */
    public MemberProfileResponse reverse(String username, Money amount) {
        return withRetry(() -> doReverse(username, amount));
    }

    private MemberProfileResponse doPay(String username, Money amount) {
        Member member = requireMember(username);
        member.recordPayment(amount);
        Member saved = memberRepository.save(member);
        eventPublisher.publishEvent(new MemberSecurityEvent.FinePaidEvent(
            saved.getId(), amount.amount().toPlainString(), amount.currency(), Instant.now()));
        return memberService.toProfile(saved);
    }

    private MemberProfileResponse doReverse(String username, Money amount) {
        Member member = requireMember(username);
        member.reversePayment(amount);
        Member saved = memberRepository.save(member);
        eventPublisher.publishEvent(new MemberSecurityEvent.FineRefundedEvent(
            saved.getId(), amount.amount().toPlainString(), amount.currency(), Instant.now()));
        return memberService.toProfile(saved);
    }

    private MemberProfileResponse withRetry(Supplier<MemberProfileResponse> work) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return transactionTemplate.execute(status -> work.get());
            } catch (ConcurrencyFailureException ex) {
                if (attempt == MAX_ATTEMPTS) {
                    throw new ApiException(HttpStatus.CONFLICT,
                        "Payment could not be completed because of concurrent activity. Retry.");
                }
            } catch (ApiException | IllegalArgumentException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                if (attempt == MAX_ATTEMPTS) {
                    throw ex;
                }
            }
        }
        throw new ApiException(HttpStatus.CONFLICT, "Payment failed");
    }

    private Member requireMember(String username) {
        return memberRepository.findByUsername(username)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Member not found"));
    }
}
