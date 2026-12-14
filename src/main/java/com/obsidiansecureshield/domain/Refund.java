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
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

/**
 * A refund is its own row so the money movement can be audited and reconciled
 * without changing the original payment amount.
 */
@Entity
@Table(name = "payment_refunds")
@EntityListeners(AuditingEntityListener.class)
public class Refund {

    public enum Status {
        PENDING,
        SUCCEEDED,
        FAILED
    }

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "transaction_id", nullable = false)
    private UUID transactionId;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "amount", column = @Column(name = "amount_value")),
        @AttributeOverride(name = "currency", column = @Column(name = "amount_currency", length = 3))
    })
    private Money amount;

    @Column(length = 200)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.PENDING;

    @Column(name = "provider_ref", length = 80)
    private String providerRef;

    @Column(name = "failure_reason", length = 120)
    private String failureReason;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Refund() {
        // for JPA
    }

    private Refund(UUID transactionId, Money amount, String reason) {
        this.transactionId = transactionId;
        this.amount = amount;
        this.reason = reason;
    }

    public static Refund request(UUID transactionId, Money amount, String reason) {
        if (transactionId == null) {
            throw new IllegalArgumentException("A transaction is required");
        }
        if (amount.amount().signum() <= 0) {
            throw new IllegalArgumentException("Refund amount must be greater than zero");
        }
        return new Refund(transactionId, amount, reason);
    }

    public void markSucceeded(String reference) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Only a pending refund can succeed");
        }
        this.status = Status.SUCCEEDED;
        this.providerRef = reference;
    }

    public void markFailed(String reason) {
        if (status != Status.PENDING) {
            throw new IllegalStateException("Only a pending refund can fail");
        }
        this.status = Status.FAILED;
        this.failureReason = reason == null ? null : reason.length() > 120 ? reason.substring(0, 120) : reason;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Money getAmount() {
        return amount;
    }

    public String getReason() {
        return reason;
    }

    public Status getStatus() {
        return status;
    }

    public String getProviderRef() {
        return providerRef;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
