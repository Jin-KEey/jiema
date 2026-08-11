package com.apistation.provider.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;

@Entity
@Table(name = "provider_product_mapping")
public class ProviderProductMapping {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "product_sku_id", nullable = false, updatable = false)
    private Long productSkuId;

    @Column(name = "external_product_code", nullable = false, length = 128)
    private String externalProductCode;

    /** Optional Haozhuma 对接码 UID. Other providers leave this empty. */
    @Column(name = "external_product_uid", length = 128)
    private String externalProductUid;

    @Column(name = "provider_cost", nullable = false, precision = 19, scale = 4)
    private BigDecimal providerCost;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "route_priority", nullable = false)
    private int routePriority;

    @Column(nullable = false, length = 32)
    private String status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "last_sync_at")
    private LocalDateTime lastSyncAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ProviderProductMapping() {
    }

    private ProviderProductMapping(
            Long providerId,
            Long productSkuId,
            String externalProductCode,
            String externalProductUid,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status) {
        this.providerId = requirePositive(providerId, "providerId");
        this.productSkuId = requirePositive(productSkuId, "productSkuId");
        assign(externalProductCode, externalProductUid, providerCost, currency, routePriority);
        this.status = normalizeStatus(status);
    }

    public static ProviderProductMapping create(
            Long providerId,
            Long productSkuId,
            String externalProductCode,
            String externalProductUid,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status) {
        return new ProviderProductMapping(
                providerId, productSkuId, externalProductCode, externalProductUid, providerCost,
                currency, routePriority, status);
    }

    public static ProviderProductMapping create(
            Long providerId,
            Long productSkuId,
            String externalProductCode,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status) {
        return create(providerId, productSkuId, externalProductCode, null,
                providerCost, currency, routePriority, status);
    }

    public void update(
            String externalProductCode,
            String externalProductUid,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status) {
        assign(externalProductCode, externalProductUid, providerCost, currency, routePriority);
        this.status = normalizeStatus(status);
    }

    public void update(
            String externalProductCode,
            BigDecimal providerCost,
            String currency,
            int routePriority,
            String status) {
        update(externalProductCode, null, providerCost, currency, routePriority, status);
    }

    public void changeStatus(String targetStatus) {
        this.status = normalizeStatus(targetStatus);
    }

    @PrePersist
    void onCreate() {
        if (updatedAt == null) {
            updatedAt = LocalDateTime.now();
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public Long providerId() { return providerId; }
    public Long productSkuId() { return productSkuId; }
    public String externalProductCode() { return externalProductCode; }
    public String externalProductUid() { return externalProductUid; }
    public BigDecimal providerCost() { return providerCost; }
    public String currency() { return currency; }
    public int routePriority() { return routePriority; }
    public String status() { return status; }
    public long version() { return version; }
    public LocalDateTime lastSyncAt() { return lastSyncAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private void assign(
            String externalProductCode,
            String externalProductUid,
            BigDecimal providerCost,
            String currency,
            int routePriority) {
        this.externalProductCode = requireIdentifier(externalProductCode);
        this.externalProductUid = optionalIdentifier(externalProductUid);
        this.providerCost = normalizeCost(providerCost);
        this.currency = requireCurrency(currency);
        if (routePriority < 0) {
            throw new IllegalArgumentException("routePriority must not be negative");
        }
        this.routePriority = routePriority;
    }

    private static String requireIdentifier(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("externalProductCode must not be blank");
        }
        String normalized = value.strip();
        if (normalized.length() > 128
                || !normalized.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")) {
            throw new IllegalArgumentException("externalProductCode is invalid");
        }
        return normalized;
    }

    private static String optionalIdentifier(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return requireIdentifier(value);
    }

    private static BigDecimal normalizeCost(BigDecimal value) {
        if (value == null) {
            throw new IllegalArgumentException("providerCost must not be null");
        }
        BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
        if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
            throw new IllegalArgumentException("providerCost is outside DECIMAL(19,4)");
        }
        return normalized;
    }

    private static String requireCurrency(String value) {
        if (value == null || !value.strip().matches("[A-Za-z]{3}")) {
            throw new IllegalArgumentException("currency must be a three-letter code");
        }
        return value.strip().toUpperCase(Locale.ROOT);
    }

    private static String normalizeStatus(String value) {
        String normalized = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(normalized) && !"INACTIVE".equals(normalized)) {
            throw new IllegalArgumentException("status must be ACTIVE or INACTIVE");
        }
        return normalized;
    }

    private static Long requirePositive(Long value, String name) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
