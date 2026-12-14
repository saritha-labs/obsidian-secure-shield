package com.obsidiansecureshield.service;

import com.obsidiansecureshield.domain.Member;
import com.obsidiansecureshield.domain.Money;
import com.obsidiansecureshield.domain.PaymentMethod;
import com.obsidiansecureshield.domain.PaymentStatus;
import com.obsidiansecureshield.domain.PaymentTransaction;
import com.obsidiansecureshield.domain.Refund;
import com.obsidiansecureshield.dto.ChargeRequest;
import com.obsidiansecureshield.dto.PaymentMethodResponse;
import com.obsidiansecureshield.dto.PaymentResponse;
import com.obsidiansecureshield.dto.ReconciliationResponse;
import com.obsidiansecureshield.dto.RefundResponse;
import com.obsidiansecureshield.dto.TokenizeCardRequest;
import com.obsidiansecureshield.exception.ApiException;
import com.obsidiansecureshield.payment.ChargeCommand;
import com.obsidiansecureshield.payment.DistributedLock;
import com.obsidiansecureshield.payment.PaymentProvider;
import com.obsidiansecureshield.payment.ProviderResult;
import com.obsidiansecureshield.payment.ProviderStatus;
import com.obsidiansecureshield.payment.SettlementRecord;
import com.obsidiansecureshield.repository.PaymentMethodRepository;
import com.obsidiansecureshield.repository.PaymentTransactionRepository;
import com.obsidiansecureshield.repository.RefundRepository;
import com.obsidiansecureshield.security.CardDataGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Card payment flow. Every money movement follows the same order:
 * validate, lock the member, call the provider, settle the fine, and refund
 * automatically when settlement fails. Card data never enters this class.
 */
@Service
@Slf4j
public class CardPaymentService {

    private static final List<PaymentStatus> SETTLED_STATUSES = List.of(
        PaymentStatus.CAPTURED, PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED);

    private final PaymentMethodRepository paymentMethodRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final RefundRepository refundRepository;
    private final PaymentProvider paymentProvider;
    private final DistributedLock distributedLock;
    private final PaymentService paymentService;
    private final MemberService memberService;
    private final AuditService auditService;
    private final long lockTtlSeconds;

    public CardPaymentService(PaymentMethodRepository paymentMethodRepository,
                              PaymentTransactionRepository paymentTransactionRepository,
                              RefundRepository refundRepository,
                              PaymentProvider paymentProvider,
                              DistributedLock distributedLock,
                              PaymentService paymentService,
                              MemberService memberService,
                              AuditService auditService,
                              @Value("${shield.payments.lock-ttl-seconds:10}") long lockTtlSeconds) {
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.refundRepository = refundRepository;
        this.paymentProvider = paymentProvider;
        this.distributedLock = distributedLock;
        this.paymentService = paymentService;
        this.memberService = memberService;
        this.auditService = auditService;
        this.lockTtlSeconds = lockTtlSeconds;
    }

    @Transactional
    public PaymentMethodResponse tokenize(String username, TokenizeCardRequest request) {
        CardDataGuard.assertTokenized(request.providerToken());
        String fingerprint = CardDataGuard.fingerprint(request.providerToken());
        PaymentMethod existing = paymentMethodRepository
            .findByMemberUsernameAndFingerprint(username, fingerprint).orElse(null);
        if (existing != null) {
            existing.reactivate();
            return toMethodResponse(paymentMethodRepository.save(existing));
        }
        PaymentMethod method = PaymentMethod.store(username, paymentProvider.name(), request.providerToken(),
            request.brand(), request.last4(), request.expMonth(), request.expYear(), fingerprint);
        PaymentMethod saved = paymentMethodRepository.save(method);
        auditService.record("PAYMENT_METHOD_ADDED", username + " | " + saved.masked());
        return toMethodResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<PaymentMethodResponse> methods(String username) {
        return paymentMethodRepository.findByMemberUsernameAndActiveTrueOrderByCreatedAtDesc(username)
            .stream().map(this::toMethodResponse).toList();
    }

    @Transactional
    public void removeMethod(String username, UUID id) {
        PaymentMethod method = paymentMethodRepository.findByIdAndMemberUsername(id, username)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Payment method not found"));
        method.deactivate();
        paymentMethodRepository.save(method);
        auditService.record("PAYMENT_METHOD_REMOVED", username + " | " + method.masked());
    }

    /**
     * A charge is idempotent on the Idempotency-Key header: the same key returns
     * the first result and a retry can never move the money twice.
     */
    public PaymentResponse charge(String username, ChargeRequest request, String idempotencyKey) {
        String key = requireIdempotencyKey(idempotencyKey);
        PaymentTransaction replay = paymentTransactionRepository.findByIdempotencyKey(key).orElse(null);
        if (replay != null) {
            assertOwned(replay, username);
            return toPaymentResponse(replay);
        }
        Money amount = Money.of(request.amount(), request.currency());
        Member member = memberService.requireMember(username);
        if (amount.isGreaterThan(member.getOutstandingFines())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Amount exceeds the outstanding fine balance");
        }
        PaymentMethod method = paymentMethodRepository.findByIdAndMemberUsername(request.paymentMethodId(), username)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Payment method not found"));
        if (!method.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "The payment method is not active");
        }
        if (method.isExpired()) {
            throw new ApiException(HttpStatus.CONFLICT, "The payment method is expired");
        }

        String owner = UUID.randomUUID().toString();
        if (!distributedLock.acquire(lockKey(username), owner, Duration.ofSeconds(lockTtlSeconds))) {
            throw new ApiException(HttpStatus.CONFLICT, "Another payment for this member is in progress");
        }
        try {
            PaymentTransaction again = paymentTransactionRepository.findByIdempotencyKey(key).orElse(null);
            if (again != null) {
                return toPaymentResponse(again);
            }
            PaymentTransaction transaction;
            try {
                transaction = paymentTransactionRepository.save(PaymentTransaction.start(
                    username, amount, paymentProvider.name(), method.getLast4(), key, request.description()));
            } catch (DataIntegrityViolationException ex) {
                PaymentTransaction existing = paymentTransactionRepository.findByIdempotencyKey(key)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "Duplicate payment request"));
                return toPaymentResponse(existing);
            }
            return authorizeAndSettle(transaction, method);
        } finally {
            distributedLock.release(lockKey(username), owner);
        }
    }

    public PaymentResponse confirm(String username, UUID transactionId, String challengeToken) {
        PaymentTransaction transaction = requireTransaction(transactionId);
        assertOwned(transaction, username);
        if (transaction.getStatus() != PaymentStatus.REQUIRES_ACTION) {
            throw new ApiException(HttpStatus.CONFLICT, "This payment does not need a challenge");
        }
        String owner = UUID.randomUUID().toString();
        if (!distributedLock.acquire(lockKey(username), owner, Duration.ofSeconds(lockTtlSeconds))) {
            throw new ApiException(HttpStatus.CONFLICT, "Another payment for this member is in progress");
        }
        try {
            ProviderResult result;
            try {
                result = paymentProvider.capture(transaction.getProviderRef(), challengeToken);
            } catch (RuntimeException ex) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "The payment provider is unavailable");
            }
            if (result.status() == ProviderStatus.CAPTURED) {
                return settle(transaction, result.reference());
            }
            transaction.decline(result.declineCode() == null ? "challenge_failed" : result.declineCode());
            paymentTransactionRepository.save(transaction);
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "The 3-D Secure challenge failed");
        } finally {
            distributedLock.release(lockKey(username), owner);
        }
    }

    public RefundResponse refund(UUID transactionId, Money amount, String reason) {
        PaymentTransaction transaction = requireTransaction(transactionId);
        if (transaction.getStatus() != PaymentStatus.CAPTURED
            && transaction.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new ApiException(HttpStatus.CONFLICT, "Only a captured payment can be refunded");
        }
        if (amount.isGreaterThan(transaction.refundable())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Refund exceeds the refundable amount");
        }
        Refund refund = refundRepository.save(Refund.request(transactionId, amount, reason));
        ProviderResult result;
        try {
            result = paymentProvider.refund(transaction.getProviderRef(), amount);
        } catch (RuntimeException ex) {
            refund.markFailed("provider_unavailable");
            refundRepository.save(refund);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The payment provider is unavailable");
        }
        if (result.status() != ProviderStatus.REFUNDED) {
            refund.markFailed(result.declineCode() == null ? "refund_failed" : result.declineCode());
            refundRepository.save(refund);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The provider refused the refund");
        }
        refund.markSucceeded(result.reference());
        refundRepository.save(refund);
        transaction.refund(amount);
        paymentTransactionRepository.save(transaction);
        paymentService.reverse(transaction.getMemberUsername(), amount);
        auditService.record("PAYMENT_REFUNDED", transactionId + " | " + amount);
        return toRefundResponse(refund);
    }

    @Transactional(readOnly = true)
    public PaymentResponse get(String username, UUID transactionId) {
        PaymentTransaction transaction = requireTransaction(transactionId);
        assertOwned(transaction, username);
        return toPaymentResponse(transaction);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> history(String username) {
        return paymentTransactionRepository.findByMemberUsernameOrderByCreatedAtDesc(username)
            .stream().map(this::toPaymentResponse).toList();
    }

    /**
     * Compare the local ledger with the provider settlement report. Differences
     * are listed by reference so finance can act on them.
     */
    @Transactional(readOnly = true)
    public ReconciliationResponse reconcile(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "A valid from/to range is required");
        }
        List<PaymentTransaction> ledger = paymentTransactionRepository
            .findByStatusInAndCreatedAtBetween(SETTLED_STATUSES, from, to);
        List<SettlementRecord> providerRecords = paymentProvider.settlements(from, to);

        Map<String, SettlementRecord> byReference = new LinkedHashMap<>();
        for (SettlementRecord record : providerRecords) {
            byReference.put(record.reference(), record);
        }
        List<String> matched = new ArrayList<>();
        List<String> missingAtProvider = new ArrayList<>();
        Map<String, Boolean> ledgerReferences = new LinkedHashMap<>();
        BigDecimal ledgerTotal = BigDecimal.ZERO;
        BigDecimal providerTotal = BigDecimal.ZERO;
        String currency = "USD";
        for (PaymentTransaction transaction : ledger) {
            ledgerTotal = ledgerTotal.add(transaction.getAmount().amount());
            currency = transaction.getAmount().currency();
            String reference = transaction.getProviderRef();
            ledgerReferences.put(reference, Boolean.TRUE);
            if (reference != null && byReference.containsKey(reference)) {
                matched.add(reference);
            } else {
                missingAtProvider.add(String.valueOf(reference));
            }
        }
        List<String> missingInLedger = new ArrayList<>();
        for (SettlementRecord record : providerRecords) {
            providerTotal = providerTotal.add(record.amount().amount());
            if (!ledgerReferences.containsKey(record.reference())) {
                missingInLedger.add(record.reference());
            }
        }
        boolean balanced = missingAtProvider.isEmpty() && missingInLedger.isEmpty()
            && ledgerTotal.compareTo(providerTotal) == 0;
        return new ReconciliationResponse(from.toString(), to.toString(), ledger.size(), providerRecords.size(),
            matched, missingAtProvider, missingInLedger,
            ledgerTotal.setScale(2).toPlainString() + " " + currency,
            providerTotal.setScale(2).toPlainString() + " " + currency, balanced);
    }

    private PaymentResponse authorizeAndSettle(PaymentTransaction transaction, PaymentMethod method) {
        ProviderResult result;
        try {
            result = paymentProvider.authorize(new ChargeCommand(method.getToken(), transaction.getAmount(),
                transaction.getIdempotencyKey(), transaction.getDescription()));
        } catch (RuntimeException ex) {
            transaction.fail("provider_unavailable");
            paymentTransactionRepository.save(transaction);
            throw new ApiException(HttpStatus.BAD_GATEWAY, "The payment provider is unavailable");
        }
        if (result.status() == ProviderStatus.REQUIRES_ACTION) {
            transaction.requireAction(result.reference(), result.nextActionUrl());
            paymentTransactionRepository.save(transaction);
            return toPaymentResponse(transaction);
        }
        if (result.status() == ProviderStatus.DECLINED || result.status() == ProviderStatus.FAILED) {
            transaction.decline(result.declineCode() == null ? "declined" : result.declineCode());
            paymentTransactionRepository.save(transaction);
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "The payment was declined");
        }
        return settle(transaction, result.reference());
    }

    private PaymentResponse settle(PaymentTransaction transaction, String reference) {
        transaction.capture(reference);
        paymentTransactionRepository.save(transaction);
        try {
            paymentService.pay(transaction.getMemberUsername(), transaction.getAmount());
        } catch (RuntimeException ex) {
            // The money was captured but the fine could not be settled: give it back.
            L.error("Settlement failed for payment {}; refunding automatically", transaction.getId());
            paymentProvider.refund(reference, transaction.getAmount());
            transaction.reverse("settlement_failed");
            paymentTransactionRepository.save(transaction);
            throw new ApiException(HttpStatus.CONFLICT,
                "The payment could not be applied to the fine balance and was refunded");
        }
        auditService.record("PAYMENT_CAPTURED", transaction.getId() + " | " + transaction.getAmount());
        return toPaymentResponse(transaction);
    }

    private PaymentTransaction requireTransaction(UUID transactionId) {
        return paymentTransactionRepository.findById(transactionId)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Payment not found"));
    }

    private void assertOwned(PaymentTransaction transaction, String username) {
        if (!transaction.getMemberUsername().equalsIgnoreCase(username)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Payment not found");
        }
    }

    private String requireIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 100) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                "An Idempotency-Key header of 1-100 characters is required for payments");
        }
        return idempotencyKey;
    }

    private String lockKey(String username) {
        return "payment:" + username.toLowerCase(Locale.ROOT);
    }

    private PaymentMethodResponse toMethodResponse(PaymentMethod method) {
        return new PaymentMethodResponse(method.getId().toString(), method.getBrand(), method.getLast4(),
            method.getExpMonth(), method.getExpYear(), method.isExpired());
    }

    private PaymentResponse toPaymentResponse(PaymentTransaction transaction) {
        return new PaymentResponse(
            transaction.getId().toString(),
            transaction.getStatus().name(),
            transaction.getAmount().amount().toPlainString(),
            transaction.getAmount().currency(),
            transaction.getCardLast4(),
            transaction.getProviderRef(),
            transaction.getStatus() == PaymentStatus.REQUIRES_ACTION,
            transaction.getNextActionUrl(),
            transaction.getFailureReason(),
            transaction.getCreatedAt() == null ? Instant.now().toString() : transaction.getCreatedAt().toString());
    }

    private RefundResponse toRefundResponse(Refund refund) {
        return new RefundResponse(refund.getId().toString(), refund.getTransactionId().toString(),
            refund.getStatus().name(), refund.getAmount().amount().toPlainString(),
            refund.getAmount().currency(), refund.getProviderRef(),
            refund.getCreatedAt() == null ? Instant.now().toString() : refund.getCreatedAt().toString());
    }
}
