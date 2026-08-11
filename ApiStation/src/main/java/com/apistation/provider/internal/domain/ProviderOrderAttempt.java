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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sms_order_provider_attempt")
public class ProviderOrderAttempt {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_no", nullable = false, length = 64, unique = true, updatable = false)
    private String attemptNo;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "provider_mapping_id", updatable = false)
    private Long providerMappingId;

    @Column(name = "sequence_no", nullable = false, updatable = false)
    private int sequenceNo;

    @Column(name = "external_order_id", length = 128)
    private String externalOrderId;

    @Column(name = "request_id", length = 128, updatable = false)
    private String requestId;

    @Column(name = "provider_cost", precision = 19, scale = 4)
    private BigDecimal providerCost;

    @Column(name = "external_product_code_snapshot", length = 128, updatable = false)
    private String externalProductCodeSnapshot;

    @Column(name = "external_product_uid_snapshot", length = 128, updatable = false)
    private String externalProductUidSnapshot;

    @Column(name = "provider_cost_snapshot", precision = 19, scale = 4, updatable = false)
    private BigDecimal providerCostSnapshot;

    @Column(name = "currency_snapshot", length = 3, updatable = false)
    private String currencySnapshot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ProviderAttemptStatus status;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", length = 512)
    private String errorMessage;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ProviderOrderAttempt() {
    }

    private ProviderOrderAttempt(
            String attemptNo,
            Long orderId,
            Long providerId,
            ProviderMappingSnapshot mapping,
            String requestId,
            LocalDateTime startedAt) {
        this.attemptNo = requireText(attemptNo, 64, "attemptNo");
        this.orderId = requirePositive(orderId, "orderId");
        this.providerId = requirePositive(providerId, "providerId");
        ProviderMappingSnapshot checkedMapping = Objects.requireNonNull(mapping, "mapping must not be null");
        this.providerMappingId = checkedMapping.mappingId();
        this.externalProductCodeSnapshot = checkedMapping.externalProductCode();
        this.externalProductUidSnapshot = checkedMapping.externalProductUid();
        this.providerCostSnapshot = checkedMapping.quotedCost();
        this.currencySnapshot = checkedMapping.currency();
        this.sequenceNo = 1;
        this.requestId = requireText(requestId, 128, "requestId");
        this.status = ProviderAttemptStatus.REQUESTING;
        this.startedAt = Objects.requireNonNull(startedAt, "startedAt must not be null");
        this.createdAt = startedAt;
        this.updatedAt = startedAt;
    }

    public static ProviderOrderAttempt first(
            String attemptNo,
            Long orderId,
            Long providerId,
            ProviderMappingSnapshot mapping,
            String requestId,
            LocalDateTime startedAt) {
        return new ProviderOrderAttempt(attemptNo, orderId, providerId, mapping, requestId, startedAt);
    }

    public void markRequesting(LocalDateTime now) {
        if (status == ProviderAttemptStatus.SUCCESS || status == ProviderAttemptStatus.FAILED) {
            return;
        }
        status = ProviderAttemptStatus.REQUESTING;
        errorCode = null;
        errorMessage = null;
        updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void markPending(String code, String message, LocalDateTime now) {
        if (status == ProviderAttemptStatus.SUCCESS || status == ProviderAttemptStatus.FAILED) {
            return;
        }
        status = ProviderAttemptStatus.TIMEOUT;
        errorCode = requireText(code, 64, "code");
        errorMessage = optionalText(message, 512, "message");
        updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void succeed(
            String externalOrderId,
            BigDecimal providerCost,
            LocalDateTime finishedAt) {
        String normalizedExternalId = requireText(externalOrderId, 128, "externalOrderId");
        BigDecimal normalizedCost = normalizeMoney(providerCost);
        Objects.requireNonNull(finishedAt, "finishedAt must not be null");
        if (status == ProviderAttemptStatus.SUCCESS) {
            if (!normalizedExternalId.equals(this.externalOrderId)
                    || normalizedCost.compareTo(this.providerCost) != 0) {
                throw new IllegalStateException("provider attempt success conflicts with persisted result");
            }
            return;
        }
        if (status == ProviderAttemptStatus.FAILED) {
            throw new IllegalStateException("failed provider attempt cannot succeed");
        }
        this.externalOrderId = normalizedExternalId;
        this.providerCost = normalizedCost;
        this.status = ProviderAttemptStatus.SUCCESS;
        this.errorCode = null;
        this.errorMessage = null;
        this.finishedAt = finishedAt;
        this.updatedAt = finishedAt;
    }

    public void fail(String code, String message, LocalDateTime finishedAt) {
        Objects.requireNonNull(finishedAt, "finishedAt must not be null");
        if (status == ProviderAttemptStatus.FAILED) {
            return;
        }
        if (status == ProviderAttemptStatus.SUCCESS) {
            throw new IllegalStateException("successful provider attempt cannot fail");
        }
        status = ProviderAttemptStatus.FAILED;
        errorCode = requireText(code, 64, "code");
        errorMessage = optionalText(message, 512, "message");
        this.finishedAt = finishedAt;
        this.updatedAt = finishedAt;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    @PreUpdate
    void onUpdate() {
        if (updatedAt == null) {
            updatedAt = LocalDateTime.now();
        }
    }

    public Long id() { return id; }
    public Long orderId() { return orderId; }
    public Long providerId() { return providerId; }
    public Long providerMappingId() { return providerMappingId; }
    public String attemptNo() { return attemptNo; }
    public String requestId() { return requestId; }
    public String externalProductCodeSnapshot() { return externalProductCodeSnapshot; }
    public String externalProductUidSnapshot() { return externalProductUidSnapshot; }
    public BigDecimal providerCostSnapshot() { return providerCostSnapshot; }
    public String currencySnapshot() { return currencySnapshot; }
    public String externalOrderId() { return externalOrderId; }
    public ProviderAttemptStatus status() { return status; }

    private static Long requirePositive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static BigDecimal normalizeMoney(BigDecimal value) {
        Objects.requireNonNull(value, "providerCost must not be null");
        try {
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
                throw new IllegalArgumentException("providerCost is outside DECIMAL(19,4)");
            }
            return normalized;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("providerCost supports at most four decimal places");
        }
    }

    private static String requireText(String value, int maxLength, String field) {
        String normalized = optionalText(value, maxLength, field);
        if (normalized == null) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String optionalText(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
