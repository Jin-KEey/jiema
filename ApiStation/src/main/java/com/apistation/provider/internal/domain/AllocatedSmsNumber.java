package com.apistation.provider.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sms_number")
public class AllocatedSmsNumber {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true, updatable = false)
    private Long orderId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "provider_attempt_id", updatable = false)
    private Long providerAttemptId;

    @Column(name = "country_code", nullable = false, length = 8, updatable = false)
    private String countryCode;

    @Column(name = "phone_number_ciphertext", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String phoneNumberCiphertext;

    @Column(name = "phone_number_key_version", nullable = false, length = 64, updatable = false)
    private String phoneNumberKeyVersion;

    @Column(name = "phone_number_masked", nullable = false, length = 64, updatable = false)
    private String phoneNumberMasked;

    @Column(name = "phone_number_hash", nullable = false, length = 64, updatable = false)
    private String phoneNumberHash;

    @Column(name = "external_number_id", length = 128, updatable = false)
    private String externalNumberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private AllocatedNumberStatus status;

    @Column(name = "allocated_at", nullable = false, updatable = false)
    private LocalDateTime allocatedAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private LocalDateTime expiresAt;

    @Column(name = "released_at")
    private LocalDateTime releasedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected AllocatedSmsNumber() {
    }

    private AllocatedSmsNumber(
            Long orderId,
            Long providerId,
            Long providerAttemptId,
            String countryCode,
            String phoneNumberCiphertext,
            String phoneNumberKeyVersion,
            String phoneNumberMasked,
            String phoneNumberHash,
            String externalNumberId,
            LocalDateTime allocatedAt,
            LocalDateTime expiresAt) {
        this.orderId = requirePositive(orderId, "orderId");
        this.providerId = requirePositive(providerId, "providerId");
        this.providerAttemptId = requirePositive(providerAttemptId, "providerAttemptId");
        this.countryCode = requireText(countryCode, 8, "countryCode");
        this.phoneNumberCiphertext = requireCiphertext(phoneNumberCiphertext);
        this.phoneNumberKeyVersion = requireKeyVersion(phoneNumberKeyVersion);
        this.phoneNumberMasked = requireText(phoneNumberMasked, 64, "phoneNumberMasked");
        this.phoneNumberHash = requireHash(phoneNumberHash);
        this.externalNumberId = requireText(externalNumberId, 128, "externalNumberId");
        this.status = AllocatedNumberStatus.ACTIVE;
        this.allocatedAt = Objects.requireNonNull(allocatedAt, "allocatedAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!this.expiresAt.isAfter(this.allocatedAt)) {
            throw new IllegalArgumentException("expiresAt must be after allocatedAt");
        }
        this.createdAt = this.allocatedAt;
        this.updatedAt = this.allocatedAt;
    }

    public static AllocatedSmsNumber active(
            Long orderId,
            Long providerId,
            Long providerAttemptId,
            String countryCode,
            String phoneNumberCiphertext,
            String phoneNumberKeyVersion,
            String phoneNumberMasked,
            String phoneNumberHash,
            String externalNumberId,
            LocalDateTime allocatedAt,
            LocalDateTime expiresAt) {
        return new AllocatedSmsNumber(
                orderId, providerId, providerAttemptId, countryCode,
                phoneNumberCiphertext, phoneNumberKeyVersion, phoneNumberMasked, phoneNumberHash,
                externalNumberId, allocatedAt, expiresAt);
    }

    public boolean matches(
            Long providerId,
            String externalNumberId,
            String phoneNumberHash) {
        return Objects.equals(this.providerId, providerId)
                && Objects.equals(this.externalNumberId, externalNumberId)
                && Objects.equals(this.phoneNumberHash, phoneNumberHash);
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public Long orderId() { return orderId; }
    public Long providerId() { return providerId; }
    public String externalNumberId() { return externalNumberId; }
    public String phoneNumberHash() { return phoneNumberHash; }
    public String phoneNumberKeyVersion() { return phoneNumberKeyVersion; }
    public LocalDateTime allocatedAt() { return allocatedAt; }
    public LocalDateTime expiresAt() { return expiresAt; }

    private static Long requirePositive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String requireCiphertext(String value) {
        String ciphertext = requireText(value, Integer.MAX_VALUE, "phoneNumberCiphertext");
        if (!(ciphertext.startsWith("v1:") || ciphertext.startsWith("v2:"))) {
            throw new IllegalArgumentException("phoneNumberCiphertext is invalid");
        }
        return ciphertext;
    }

    private static String requireKeyVersion(String value) {
        String version = requireText(value, 64, "phoneNumberKeyVersion");
        if (!version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException("phoneNumberKeyVersion is invalid");
        }
        return version;
    }

    private static String requireHash(String value) {
        String hash = requireText(value, 64, "phoneNumberHash");
        if (!hash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("phoneNumberHash is invalid");
        }
        return hash;
    }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
