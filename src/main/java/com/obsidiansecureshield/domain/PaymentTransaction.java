package com.obsidiansecureshield.domain;

import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Payment ledger row. It stores the provider token reference, never a card
 * number. The state machine is enforced here so a webhook, a retry or a refund
 * cannot put the row into an impossible state.
 */
@Entity
@Table(name = "payment_transactions")
@EntityListeners(AuditingEntityListener.class)
public class PaymentTransaction {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "member_username", nullable = false, length = 64)
    private String memberUsername;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "amount", column = @Column(name = "amount_value")),
        @AttributeOverride(name = "currency", column = @Column(name = "amount_currency", length = 3))
    })
    private Money amount;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "amount", column = @Column(name = "refunded_value")),
        @AttributeOverride(name = "currency", column = @Column(name = "refunded_currency", length = 3))
    })
    private Money refundedAmount = Money.zero("USD");

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private PaymentStatus status = PaymentStatus.PENDING;

    @Column(nullable = false, length = 32)
    private String provider;

    @Column(name = "provider_ref", length = 80)
    private String providerRef;

    @Column(name = "card_last4", length = 4)
    private String cardLast4;

    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    @Column(length = 200)
    private String description;

    @Column(name = "failure_reason", length = 120)
    private String failureReason;

    @Column(name = "next_action_url", length = 300)
    private String nextActionUrl;

    @Version
    private long version;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    protected PaymentTransaction() {
        // for JPA
    }

    private PaymentTransaction(String memberUsername, Money amount, String provider,
                               String cardLast4, String idempotencyKey, String description) {
        if (amount.amount().signum() <= 0) {
            throw new IllegalArgumentException("Payment amount must be greater than zero");
        }
        this.memberUsername = memberUsername;
        this.amount = amount;
        this.refundedAmount = Money.zero(amount.currency());
        this.provider = provider;
        this.cardLast4 = cardLast4;
        this.idempotencyKey = idempotencyKey;
        this.description = description;
    }

    public static PaymentTransaction start(String memberUsername, Money amount, String provider,
                                           String cardLast4, String idempotencyKey, String description) {
        if (memberUsername == null || memberUsername.isBlank()) {
            throw new IllegalArgumentException("Member username is required");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency key is required");
        }
        return new PaymentTransaction(memberUsername, amount, provider, cardLast4, idempotencyKey, description);
    }

    /**
     * Strong customer authentication (3-D Secure) is required before capture.
     * The provider reference is kept so the challenge can be confirmed later.
     */
    public void requireAction(String reference, String url) {
        if (status != PaymentStatus.PENDING) {
            throw new IllegalStateException("Only a pending payment can request a challenge");
        }
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("A provider reference is required");
        }
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("A challenge URL is required");
        }
        this.providerRef = reference;
        this.status = PaymentStatus.REQUIRES_ACTION;
        this.nextActionUrl = url;
    }

    public void capture(String reference) {
        if (status != PaymentStatus.PENDING && status != PaymentStatus.REQUIRES_ACTION) {
            throw new IllegalStateException("Only a pending payment can be captured");
        }
        if (reference == null || reference.isBlank()) {
            throw new IllegalArgumentException("A provider reference is required");
        }
        this.providerRef = reference;
        this.status = PaymentStatus.CAPTURED;
        this.nextActionUrl = null;
    }

    public void decline(String reason) {
        if (status == PaymentStatus.CAPTURED || status == PaymentStatus.REFUNDED
            || status == PaymentStatus.PARTIALLY_REFUNDED) {
            throw new IllegalStateException("A captured payment cannot be declined");
        }
        this.status = PaymentStatus.DECLINED;
        this.failureReason = trim(reason);
    }

    public void fail(String reason) {
        if (status == PaymentStatus.REFUNDED || status == PaymentStatus.PARTIALLY_REFUNDED) {
            throw new IllegalStateException("A refunded payment cannot fail");
        }
        this.status = PaymentStatus.FAILED;
        this.failureReason = trim(reason);
    }

    /** Compensation path: money was captured but the fine could not be settled. */
    public void reverse(String reason) {
        if (status != PaymentStatus.CAPTURED) {
            throw new IllegalStateException("Only a captured payment can be reversed");
        }
        this.refundedAmount = amount;
        this.status = PaymentStatus.REFUNDED;
        this.failureReason = trim(reason);
    }

    public void refund(Money refund) {
        if (status != PaymentStatus.CAPTURED && status != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new IllegalStateException("Only a captured payment can be refunded");
        }
        if (refund.isGreaterThan(refundable())) {
            throw new IllegalArgumentException("Refund exceeds the refundable amount");
        }
        this.refundedAmount = refundedAmount.plus(refund);
        this.status = refundedAmount.equals(amount) ? PaymentStatus.REFUNDED : PaymentStatus.PARTIALLY_REFUNDED;
    }

    public Money refundable() {
        return amount.minus(refundedAmount);
    }

    private static String trim(String value) {
        return value == null ? null : value.length() > 120 ? value.substring(0, 120) : value;
    }

    public UUID getId() {
        return id;
    }

    public String getMemberUsername() {
        return memberUsername;
    }

    public Money getAmount() {
        return amount;
    }

    public Money getRefundedAmount() {
        return refundedAmount;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public String getProvider() {
        return provider;
    }

    public String getProviderRef() {
        return providerRef;
    }

    public String getCardLast4() {
        return cardLast4;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public String getDescription() {
        return description;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public String getNextActionUrl() {
        return nextActionUrl;
    }

    public long getVersion() {
        return version;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public boolean isSettled() {
        return status == PaymentStatus.CAPTURED || status == PaymentStatus.PARTIALLY_REFUNDED
            || status == PaymentStatus.REFUNDED;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PaymentTransaction other)) {
            return false;
        }
        return id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }
}
