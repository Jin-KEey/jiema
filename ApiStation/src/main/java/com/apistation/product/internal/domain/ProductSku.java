package com.apistation.product.internal.domain;

import com.apistation.product.api.SkuStatus;
import com.apistation.product.api.ProductType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "product_sku")
public class ProductSku {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sku_code", nullable = false, length = 96)
    private String skuCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "country_id", nullable = false)
    private Country country;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "service_id", nullable = false)
    private ServiceProject serviceProject;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type", nullable = false, length = 32)
    private ProductType productType;

    @Column(name = "operator_code", nullable = false, length = 64)
    private String operatorCode;

    @Column(name = "sale_price", nullable = false, precision = 19, scale = 4)
    private BigDecimal salePrice;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "validity_seconds", nullable = false)
    private int validitySeconds;

    @Column(name = "daily_limit_per_user")
    private Integer dailyLimitPerUser;

    @Column(name = "sort_no", nullable = false)
    private int sortNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private SkuStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ProductSku() {
    }

    private ProductSku(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            ProductType productType,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo,
            SkuStatus status) {
        assign(
                skuCode, country, serviceProject, productType, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo);
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public static ProductSku create(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            ProductType productType,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo,
            SkuStatus status) {
        return new ProductSku(
                skuCode, country, serviceProject, productType, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo, status);
    }

    public static ProductSku create(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo,
            SkuStatus status) {
        return create(skuCode, country, serviceProject, ProductType.VERIFICATION_CODE,
                operatorCode, salePrice, currency, validitySeconds, dailyLimitPerUser, sortNo, status);
    }

    public void update(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            ProductType productType,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo) {
        assign(
                skuCode, country, serviceProject, productType, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo);
    }

    public void update(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo) {
        update(skuCode, country, serviceProject, productType, operatorCode, salePrice, currency,
                validitySeconds, dailyLimitPerUser, sortNo);
    }

    public void changeStatus(SkuStatus targetStatus) {
        status = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    }

    public void softDelete() {
        deleted = true;
        status = SkuStatus.INACTIVE;
    }

    /**
     * Restores this record from the recycle bin. Restored SKUs remain
     * inactive until an administrator explicitly enables them again.
     */
    public void restore() {
        deleted = false;
        status = SkuStatus.INACTIVE;
    }

    private void assign(
            String skuCode,
            Country country,
            ServiceProject serviceProject,
            ProductType productType,
            String operatorCode,
            BigDecimal salePrice,
            String currency,
            int validitySeconds,
            Integer dailyLimitPerUser,
            int sortNo) {
        this.skuCode = requireText(skuCode, "skuCode");
        this.country = Objects.requireNonNull(country, "country must not be null");
        this.serviceProject = Objects.requireNonNull(serviceProject, "serviceProject must not be null");
        this.productType = Objects.requireNonNull(productType, "productType must not be null");
        this.operatorCode = requireText(operatorCode, "operatorCode");
        this.salePrice = normalizePrice(salePrice);
        this.currency = requireText(currency, "currency");
        if (validitySeconds <= 0) {
            throw new IllegalArgumentException("validitySeconds must be positive");
        }
        if (dailyLimitPerUser != null && dailyLimitPerUser <= 0) {
            throw new IllegalArgumentException("dailyLimitPerUser must be positive");
        }
        if (sortNo < 0) {
            throw new IllegalArgumentException("sortNo must not be negative");
        }
        this.validitySeconds = validitySeconds;
        this.dailyLimitPerUser = dailyLimitPerUser;
        this.sortNo = sortNo;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public String skuCode() { return skuCode; }
    public Country country() { return country; }
    public ServiceProject serviceProject() { return serviceProject; }
    public ProductType productType() { return productType; }
    public String operatorCode() { return operatorCode; }
    public BigDecimal salePrice() { return salePrice; }
    public String currency() { return currency; }
    public int validitySeconds() { return validitySeconds; }
    public Integer dailyLimitPerUser() { return dailyLimitPerUser; }
    public int sortNo() { return sortNo; }
    public SkuStatus status() { return status; }
    public long version() { return version; }
    public boolean isDeleted() { return deleted; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private static BigDecimal normalizePrice(BigDecimal value) {
        Objects.requireNonNull(value, "salePrice must not be null");
        BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
        if (normalized.signum() < 0 || normalized.precision() > 19) {
            throw new IllegalArgumentException("salePrice is outside DECIMAL(19,4)");
        }
        return normalized;
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.strip();
    }
}
