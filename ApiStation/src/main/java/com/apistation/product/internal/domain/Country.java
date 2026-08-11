package com.apistation.product.internal.domain;

import com.apistation.product.api.CountryStatus;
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
@Table(name = "product_country")
public class Country {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "country_code", nullable = false, length = 8)
    private String countryCode;

    @Column(name = "dial_code", length = 16)
    private String dialCode;

    @Column(name = "name_cn", nullable = false, length = 128)
    private String nameCn;

    @Column(name = "name_en", length = 128)
    private String nameEn;

    @Column(name = "icon_url", length = 512)
    private String iconUrl;

    @Column(name = "sort_no", nullable = false)
    private int sortNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CountryStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected Country() {
    }

    private Country(
            String countryCode,
            String dialCode,
            String nameCn,
            String nameEn,
            String iconUrl,
            int sortNo,
            CountryStatus status) {
        this.countryCode = requireText(countryCode, "countryCode");
        this.dialCode = optionalText(dialCode);
        this.nameCn = requireText(nameCn, "nameCn");
        this.nameEn = optionalText(nameEn);
        this.iconUrl = optionalText(iconUrl);
        this.sortNo = sortNo;
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public static Country create(
            String countryCode,
            String dialCode,
            String nameCn,
            String nameEn,
            String iconUrl,
            int sortNo,
            CountryStatus status) {
        return new Country(countryCode, dialCode, nameCn, nameEn, iconUrl, sortNo, status);
    }

    public void update(
            String countryCode,
            String dialCode,
            String nameCn,
            String nameEn,
            String iconUrl,
            int sortNo) {
        this.countryCode = requireText(countryCode, "countryCode");
        this.dialCode = optionalText(dialCode);
        this.nameCn = requireText(nameCn, "nameCn");
        this.nameEn = optionalText(nameEn);
        this.iconUrl = optionalText(iconUrl);
        this.sortNo = sortNo;
    }

    public void changeStatus(CountryStatus targetStatus) {
        this.status = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    }

    public void softDelete() {
        deleted = true;
        status = CountryStatus.INACTIVE;
    }

    /**
     * Restores this record from the recycle bin. Restored records remain
     * inactive until an administrator explicitly enables them again.
     */
    public void restore() {
        deleted = false;
        status = CountryStatus.INACTIVE;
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
    public String countryCode() { return countryCode; }
    public String dialCode() { return dialCode; }
    public String nameCn() { return nameCn; }
    public String nameEn() { return nameEn; }
    public String iconUrl() { return iconUrl; }
    public int sortNo() { return sortNo; }
    public CountryStatus status() { return status; }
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
