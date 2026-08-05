package com.apistation.provider.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.LocalDateTime;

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

    public Long id() { return id; }
    public Long providerId() { return providerId; }
    public Long productSkuId() { return productSkuId; }
    public String externalProductCode() { return externalProductCode; }
    public BigDecimal providerCost() { return providerCost; }
    public String currency() { return currency; }
    public int routePriority() { return routePriority; }
    public String status() { return status; }
    public long version() { return version; }
    public LocalDateTime lastSyncAt() { return lastSyncAt; }
    public LocalDateTime updatedAt() { return updatedAt; }
}
