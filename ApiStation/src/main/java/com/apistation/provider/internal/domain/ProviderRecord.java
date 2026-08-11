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

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "provider")
public class ProviderRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "provider_code", nullable = false, length = 64, unique = true, updatable = false)
    private String providerCode;

    @Column(name = "provider_name", nullable = false, length = 128)
    private String providerName;

    @Column(name = "provider_type", nullable = false, length = 32)
    private String providerType;

    @Column(nullable = false)
    private int priority;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "health_status", nullable = false, length = 32)
    private String healthStatus;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ProviderRecord() {
    }

    private ProviderRecord(String providerCode, String providerName, LocalDateTime now) {
        this.providerCode = requireText(providerCode, 64, "providerCode");
        this.providerName = requireText(providerName, 128, "providerName");
        this.providerType = "MOCK";
        this.priority = 100;
        this.status = "ACTIVE";
        this.healthStatus = "UP";
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    public static ProviderRecord mock(String providerCode, LocalDateTime now) {
        return new ProviderRecord(providerCode, "Mock SMS Provider", now);
    }

    public boolean isUsableByAdapter(String expectedProviderCode) {
        if (!isCompatibleWithAdapter(expectedProviderCode) || !isActive()) {
            return false;
        }
        return true;
    }

    public boolean isCompatibleWithAdapter(String expectedProviderCode) {
        if (!providerCode.equals(expectedProviderCode)) {
            return false;
        }
        return "MOCK".equals(providerCode)
                ? "MOCK".equals(providerType)
                : "HTTP_API".equals(providerType);
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public void activate() {
        status = "ACTIVE";
    }

    public void deactivate() {
        status = "INACTIVE";
    }

    public void enterMaintenance() {
        status = "MAINTENANCE";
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
    public String providerCode() { return providerCode; }
    public String providerName() { return providerName; }
    public String providerType() { return providerType; }
    public int priority() { return priority; }
    public String status() { return status; }
    public String healthStatus() { return healthStatus; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }
}
