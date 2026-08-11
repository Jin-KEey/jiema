package com.apistation.product.internal.domain;

import com.apistation.product.api.ServiceStatus;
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
import jakarta.persistence.Version;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "product_service")
public class ServiceProject {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "service_code", nullable = false, length = 64)
    private String serviceCode;

    @Column(name = "service_name", nullable = false, length = 128)
    private String serviceName;

    @Column(name = "platform_name", length = 128)
    private String platformName;

    @Column(length = 512)
    private String description;

    @Column(name = "icon_url", length = 512)
    private String iconUrl;

    @Column(name = "sort_no", nullable = false)
    private int sortNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ServiceStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ServiceProject() {
    }

    private ServiceProject(
            String serviceCode,
            String serviceName,
            String platformName,
            String description,
            String iconUrl,
            int sortNo,
            ServiceStatus status) {
        this.serviceCode = requireText(serviceCode, "serviceCode");
        this.serviceName = requireText(serviceName, "serviceName");
        this.platformName = optionalText(platformName);
        this.description = optionalText(description);
        this.iconUrl = optionalText(iconUrl);
        this.sortNo = sortNo;
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public static ServiceProject create(
            String serviceCode,
            String serviceName,
            String platformName,
            String description,
            String iconUrl,
            int sortNo,
            ServiceStatus status) {
        return new ServiceProject(
                serviceCode, serviceName, platformName, description, iconUrl, sortNo, status);
    }

    public void update(
            String serviceCode,
            String serviceName,
            String platformName,
            String description,
            String iconUrl,
            int sortNo) {
        this.serviceCode = requireText(serviceCode, "serviceCode");
        this.serviceName = requireText(serviceName, "serviceName");
        this.platformName = optionalText(platformName);
        this.description = optionalText(description);
        this.iconUrl = optionalText(iconUrl);
        this.sortNo = sortNo;
    }

    public void changeStatus(ServiceStatus targetStatus) {
        status = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    }

    public void softDelete() {
        deleted = true;
        status = ServiceStatus.INACTIVE;
    }

    /**
     * Restores this record from the recycle bin. Restored records remain
     * inactive until an administrator explicitly enables them again.
     */
    public void restore() {
        deleted = false;
        status = ServiceStatus.INACTIVE;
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
    public String serviceCode() { return serviceCode; }
    public String serviceName() { return serviceName; }
    public String platformName() { return platformName; }
    public String description() { return description; }
    public String iconUrl() { return iconUrl; }
    public int sortNo() { return sortNo; }
    public ServiceStatus status() { return status; }
    public long version() { return version; }
    public boolean isDeleted() { return deleted; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.strip();
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
