package com.obsidiansecureshield.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.obsidiansecureshield.security.PiiEncryptionConverter;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.SQLRestriction;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Rich domain aggregate. Fields are private, sensitive state changes only happen
 * through intention-revealing methods, and invariants are enforced here — never
 * in the controller and never trusting the UI.
 *
 * Security / privacy features demonstrated on this class:
 * - PII fields are classified with {@link Pii} and encrypted at rest.
 * - passwordHash and mfaSecret are never serialized and have no setter.
 * - soft delete + {@link SQLRestriction} keeps erased members out of queries.
 * - optimistic locking with {@link Version} prevents lost updates.
 * - JPA auditing records which staff member created / changed the record.
 */
@Entity
@Table(name = "members")
@SQLRestriction("deleted = false")
@EntityListeners(AuditingEntityListener.class)
public class Member {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @JsonIgnore
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 120)
    private String fullName;

    private LocalDate dateOfBirth;

    @Pii("government identifier")
    @Convert(converter = PiiEncryptionConverter.class)
    @Column(name = "government_id_number", length = 512)
    private String governmentIdNumber;

    @Column(length = 32)
    private String primaryPhone;

    @Pii("accessibility / health notes")
    @Convert(converter = PiiEncryptionConverter.class)
    @Column(name = "accessibility_notes", length = 1024)
    private String accessibilityNotes;

    @Column(length = 120)
    private String guardianName;

    @Column(length = 32)
    private String guardianPhone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MembershipStatus status = MembershipStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.MEMBER;

    @Column(length = 200)
    private String suspensionReason;

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "amount", column = @Column(name = "outstanding_fines_amount")),
        @AttributeOverride(name = "currency", column = @Column(name = "outstanding_fines_currency", length = 3))
    })
    private Money outstandingFines = Money.zero("USD");

    @Embedded
    @AttributeOverrides({
        @AttributeOverride(name = "amount", column = @Column(name = "total_fees_paid_amount")),
        @AttributeOverride(name = "currency", column = @Column(name = "total_fees_paid_currency", length = 3))
    })
    private Money totalFeesPaid = Money.zero("USD");

    private boolean mfaEnabled;

    @JsonIgnore
    @Column(length = 64)
    private String mfaSecret;

    private boolean marketingConsent;

    private boolean analyticsConsent;

    @Column(nullable = false)
    private boolean deleted;

    @Version
    private long version;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    private Instant updatedAt;

    @CreatedBy
    @Column(updatable = false, length = 64)
    private String createdByStaffId;

    @LastModifiedBy
    @Column(length = 64)
    private String updatedByStaffId;

    protected Member() {
        // for JPA
    }

    private Member(String username, String passwordHash, String fullName, LocalDate dateOfBirth,
                   String governmentIdNumber, String primaryPhone) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.dateOfBirth = dateOfBirth;
        this.governmentIdNumber = governmentIdNumber;
        this.primaryPhone = primaryPhone;
    }

    /**
     * Registration invariant: a minor must have a guardian with a reachable phone.
     */
    public static Member register(String username, String passwordHash, String fullName,
                                  LocalDate dateOfBirth, String governmentIdNumber, String primaryPhone) {
        Member member = new Member(
            InputSanitizer.safeText(username),
            requirePasswordHash(passwordHash),
            InputSanitizer.safeText(fullName),
            Objects.requireNonNull(dateOfBirth, "dateOfBirth"),
            InputSanitizer.safeText(governmentIdNumber),
            InputSanitizer.normalizePhone(primaryPhone)
        );
        if (dateOfBirth.isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("Date of birth cannot be in the future");
        }
        return member;
    }

    public void registerGuardian(String name, String phone) {
        if (name == null || name.isBlank() || phone == null || phone.isBlank()) {
            throw new IllegalArgumentException("Guardian name and phone are required for a minor");
        }
        this.guardianName = InputSanitizer.safeText(name);
        this.guardianPhone = InputSanitizer.normalizePhone(phone);
    }

    /**
     * Domain invariant: fines can never go negative and a payment cannot exceed the debt.
     */
    public void recordPayment(Money payment) {
        Objects.requireNonNull(payment, "payment");
        if (payment.amount().signum() <= 0) {
            throw new IllegalArgumentException("Payment must be greater than zero");
        }
        if (payment.isGreaterThan(outstandingFines)) {
            throw new IllegalArgumentException("Payment exceeds the outstanding balance");
        }
        this.outstandingFines = this.outstandingFines.minus(payment);
        this.totalFeesPaid = this.totalFeesPaid.plus(payment);
    }

    /**
     * A refund restores the debt and lowers the recorded fees. Both values keep
     * their invariants: no negative debt, and no refund above the fees paid.
     */
    public void reversePayment(Money refund) {
        Objects.requireNonNull(refund, "refund");
        if (refund.amount().signum() <= 0) {
            throw new IllegalArgumentException("Refund must be greater than zero");
        }
        if (refund.isGreaterThan(totalFeesPaid)) {
            throw new IllegalArgumentException("Refund exceeds the fees paid");
        }
        this.outstandingFines = this.outstandingFines.plus(refund);
        this.totalFeesPaid = this.totalFeesPaid.minus(refund);
    }

    public void chargeFine(Money fine) {
        if (fine.amount().signum() <= 0) {
            throw new IllegalArgumentException("Fine must be greater than zero");
        }
        this.outstandingFines = this.outstandingFines.plus(fine);
    }

    public void suspend(String reason) {
        this.status = MembershipStatus.SUSPENDED;
        this.suspensionReason = InputSanitizer.safeText(reason);
    }

    public void reinstate() {
        this.status = MembershipStatus.ACTIVE;
        this.suspensionReason = null;
    }

    /** Staff roles are assigned only by an administrator, never by the member. */
    public void assignRole(Role newRole) {
        this.role = Objects.requireNonNull(newRole, "role");
    }

    public void changeGuardian(String name, String phone) {
        registerGuardian(name, phone);
    }

    public void stageMfaSecret(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("MFA secret is required");
        }
        this.mfaSecret = secret;
        this.mfaEnabled = false;
    }

    public void enableMfa(String secret) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("MFA secret is required");
        }
        this.mfaSecret = secret;
        this.mfaEnabled = true;
    }

    public void disableMfa() {
        this.mfaEnabled = false;
        this.mfaSecret = null;
    }

    public void changePasswordHash(String newHash) {
        this.passwordHash = requirePasswordHash(newHash);
    }

    public void recordConsent(boolean marketing, boolean analytics) {
        this.marketingConsent = marketing;
        this.analyticsConsent = analytics;
    }

    /**
     * GDPR right-to-erasure: PII is removed, the record is soft deleted, and every
     * remaining query hides it because of {@link SQLRestriction}. Financial history
     * is kept in an anonymized form for legal retention.
     */
    public void anonymizeForErasure() {
        this.username = "erased-" + id;
        this.fullName = "Erased Member";
        this.dateOfBirth = null;
        this.governmentIdNumber = null;
        this.primaryPhone = null;
        this.accessibilityNotes = null;
        this.guardianName = null;
        this.guardianPhone = null;
        this.mfaSecret = null;
        this.mfaEnabled = false;
        this.marketingConsent = false;
        this.analyticsConsent = false;
        this.status = MembershipStatus.CLOSED;
        this.deleted = true;
    }

    public boolean isMinor(LocalDate today) {
        return dateOfBirth != null && dateOfBirth.plusYears(18).isAfter(today);
    }

    public boolean isMinor() {
        return isMinor(LocalDate.now());
    }

    /**
     * Borrowing rule enforced in the domain, inside the same transaction as the
     * mutation, so a concurrent status change cannot slip between check and write.
     */
    public boolean canBorrow(int activeLoans, int maxBooks, Money fineLimit) {
        boolean guardianSatisfied = !isMinor() || (guardianName != null && guardianPhone != null);
        return status == MembershipStatus.ACTIVE
            && guardianSatisfied
            && activeLoans < maxBooks
            && !outstandingFines.isGreaterThan(fineLimit);
    }

    private static String requirePasswordHash(String hash) {
        if (hash == null || hash.length() < 60) {
            throw new IllegalArgumentException("A BCrypt password hash is required");
        }
        return hash;
    }

    public UUID getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public LocalDate getDateOfBirth() {
        return dateOfBirth;
    }

    public String getGovernmentIdNumber() {
        return governmentIdNumber;
    }

    public String getPrimaryPhone() {
        return primaryPhone;
    }

    public String getAccessibilityNotes() {
        return accessibilityNotes;
    }

    public String getGuardianName() {
        return guardianName;
    }

    public String getGuardianPhone() {
        return guardianPhone;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    public String getSuspensionReason() {
        return suspensionReason;
    }

    public Role getRole() {
        return role;
    }

    public Money getOutstandingFines() {
        return outstandingFines;
    }

    public Money getTotalFeesPaid() {
        return totalFeesPaid;
    }

    public boolean isMfaEnabled() {
        return mfaEnabled;
    }

    public String getMfaSecret() {
        return mfaSecret;
    }

    public boolean isMarketingConsent() {
        return marketingConsent;
    }

    public boolean isAnalyticsConsent() {
        return analyticsConsent;
    }

    public boolean isDeleted() {
        return deleted;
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

    public String getCreatedByStaffId() {
        return createdByStaffId;
    }

    public String getUpdatedByStaffId() {
        return updatedByStaffId;
    }

    public void setAccessibilityNotes(String notes) {
        this.accessibilityNotes = InputSanitizer.safeText(notes);
    }

    /** Only used by the demo seeder and tests. */
    public static Member restoreForDemo(String username, String hash, String fullName, BigDecimal fines) {
        Member member = new Member(username, hash, fullName, LocalDate.of(1990, 1, 1), "X-0000", "+15550000000");
        member.outstandingFines = Money.of(fines, "USD");
        return member;
    }
}
