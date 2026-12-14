package com.obsidiansecureshield.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.obsidiansecureshield.security.FieldEncryptor;
import com.obsidiansecureshield.security.PiiEncryptionConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * A saved payment method holds only the provider token (encrypted at rest) plus
 * display data. Card numbers and CVV values are never accepted, stored or
 * logged by this service; the payment provider keeps them under PCI-DSS.
 */
@Entity
@Table(name = "payment_methods",
    uniqueConstraints = @UniqueConstraint(columnNames = {"member_username", "fingerprint"}))
@EntityListeners(AuditingEntityListener.class)
public class PaymentMethod {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(name = "member_username", nullable = false, length = 64)
    private String memberUsername;

    @Column(nullable = false, length = 32)
    private String provider;

    @JsonIgnore
    @Convert(converter = PiiEncryptionConverter.class)
    @Column(nullable = false, length = 512)
    private String token;

    @Column(nullable = false, length = 20)
    private String brand;

    @Column(name = "last4", nullable = false, length = 4)
    private String last4;

    @Column(name = "exp_month", nullable = false)
    private int expMonth;

    @Column(name = "exp_year", nullable = false)
    private int expYear;

    @JsonIgnore
    @Column(nullable = false, length = 64)
    private String fingerprint;

    @Column(nullable = false)
    private boolean active = true;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected PaymentMethod() {
        // for JPA
    }

    private PaymentMethod(String memberUsername, String provider, String token, String brand,
                          String last4, int expMonth, int expYear, String fingerprint) {
        this.memberUsername = memberUsername;
        this.provider = provider;
        this.token = token;
        this.brand = brand;
        this.last4 = last4;
        this.expMonth = expMonth;
        this.expYear = expYear;
        this.fingerprint = fingerprint;
    }

    public static PaymentMethod store(String memberUsername, String provider, String token, String brand,
                                      String last4, int expMonth, int expYear, String fingerprint) {
        if (memberUsername == null || memberUsername.isBlank()) {
            throw new IllegalArgumentException("Member username is required");
        }
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("A provider token is required");
        }
        if (last4 == null || !last4.matches("[0-9]{4}")) {
            throw new IllegalArgumentException("The last four digits are required");
        }
        if (expMonth < 1 || expMonth > 12) {
            throw new IllegalArgumentException("Expiry month must be 1-12");
        }
        if (expYear < 2000 || expYear > 2100) {
            throw new IllegalArgumentException("Expiry year is out of range");
        }
        if (brand == null || brand.isBlank() || brand.length() > 20) {
            throw new IllegalArgumentException("A card brand is required");
        }
        if (fingerprint == null || fingerprint.length() != 64) {
            throw new IllegalArgumentException("A token fingerprint is required");
        }
        return new PaymentMethod(memberUsername, provider, token, brand.trim(), last4, expMonth, expYear, fingerprint);
    }

    public boolean isExpired() {
        return YearMonth.of(expYear, expMonth).isBefore(YearMonth.of(LocalDate.now().getYear(),
            LocalDate.now().getMonthValue()));
    }

    public void deactivate() {
        this.active = false;
        this.token = FieldEncryptor.encrypt("revoked");
    }

    public void reactivate() {
        this.active = true;
    }

    public UUID getId() {
        return id;
    }

    public String getMemberUsername() {
        return memberUsername;
    }

    public String getProvider() {
        return provider;
    }

    public String getToken() {
        return token;
    }

    public String getBrand() {
        return brand;
    }

    public String getLast4() {
        return last4;
    }

    public int getExpMonth() {
        return expMonth;
    }

    public int getExpYear() {
        return expYear;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public boolean isActive() {
        return active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String masked() {
        return brand + " ****" + last4;
    }
}
