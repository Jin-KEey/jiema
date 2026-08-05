package com.apistation.openapi.internal.domain;

import com.apistation.openapi.api.ApiClientStatus;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "api_client")
public class ApiClient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "client_id", nullable = false, length = 64, unique = true)
    private String clientId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "client_name", nullable = false, length = 128)
    private String clientName;

    @Column(name = "secret_hash", nullable = false, length = 255)
    private String secretHash;

    @Column(name = "secret_ciphertext", length = 1024)
    private String secretCiphertext;

    @Column(name = "secret_key_version", length = 64)
    private String secretKeyVersion;

    @Column(name = "secret_rotated_at")
    private LocalDateTime secretRotatedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ip_whitelist_json", columnDefinition = "json")
    private String ipWhitelistJson;

    @Column(name = "rate_limit_per_minute", nullable = false)
    private int rateLimitPerMinute;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ApiClientStatus status;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected ApiClient() {
    }

    private ApiClient(
            String clientId,
            Long userId,
            String clientName,
            ApiClientCredentialMaterial credential,
            int rateLimitPerMinute,
            LocalDateTime expiresAt,
            LocalDateTime now) {
        this.clientId = requireText(clientId, "clientId", 64);
        this.userId = requirePositive(userId, "userId");
        this.clientName = requireText(clientName, "clientName", 128);
        applyCredential(credential, now);
        requireRateLimit(rateLimitPerMinute);
        requireFutureExpiration(expiresAt, now);
        this.rateLimitPerMinute = rateLimitPerMinute;
        this.status = ApiClientStatus.ACTIVE;
        this.expiresAt = expiresAt;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public static ApiClient create(
            String clientId,
            Long userId,
            String clientName,
            ApiClientCredentialMaterial credential,
            int rateLimitPerMinute,
            LocalDateTime expiresAt,
            LocalDateTime now) {
        return new ApiClient(
                clientId, userId, clientName, credential, rateLimitPerMinute, expiresAt, now);
    }

    public ApiClientStatus effectiveStatus(LocalDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        if (status == ApiClientStatus.ACTIVE && expiresAt != null && !expiresAt.isAfter(now)) {
            return ApiClientStatus.EXPIRED;
        }
        return status;
    }

    public void resetSecret(
            ApiClientCredentialMaterial credential,
            LocalDateTime requestedExpiresAt,
            LocalDateTime now) {
        LocalDateTime resolvedExpiresAt = requestedExpiresAt == null ? expiresAt : requestedExpiresAt;
        requireFutureExpiration(resolvedExpiresAt, now);
        applyCredential(credential, now);
        expiresAt = resolvedExpiresAt;
        status = ApiClientStatus.ACTIVE;
        updatedAt = now;
    }

    public void disable(LocalDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        if (effectiveStatus(now) != ApiClientStatus.ACTIVE) {
            throw new IllegalStateException("api client is not active");
        }
        status = ApiClientStatus.DISABLED;
        updatedAt = now;
    }

    public void updateIpWhitelist(String encodedWhitelist, LocalDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        ipWhitelistJson = requireText(encodedWhitelist, "encodedWhitelist", 8192);
        updatedAt = now;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = Objects.requireNonNullElse(createdAt, now);
        updatedAt = Objects.requireNonNullElse(updatedAt, now);
        secretRotatedAt = Objects.requireNonNullElse(secretRotatedAt, now);
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public String clientId() { return clientId; }
    public Long userId() { return userId; }
    public String clientName() { return clientName; }
    public String secretHash() { return secretHash; }
    public String secretCiphertext() { return secretCiphertext; }
    public String secretKeyVersion() { return secretKeyVersion; }
    public LocalDateTime secretRotatedAt() { return secretRotatedAt; }
    public String ipWhitelistJson() { return ipWhitelistJson; }
    public int rateLimitPerMinute() { return rateLimitPerMinute; }
    public ApiClientStatus status() { return status; }
    public LocalDateTime lastUsedAt() { return lastUsedAt; }
    public LocalDateTime expiresAt() { return expiresAt; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private void applyCredential(ApiClientCredentialMaterial credential, LocalDateTime now) {
        Objects.requireNonNull(credential, "credential must not be null");
        Objects.requireNonNull(now, "now must not be null");
        secretHash = requireText(credential.secretHash(), "secretHash", 255);
        secretCiphertext = requireText(credential.secretCiphertext(), "secretCiphertext", 1024);
        secretKeyVersion = requireText(credential.secretKeyVersion(), "secretKeyVersion", 64);
        secretRotatedAt = now;
    }

    private static void requireFutureExpiration(LocalDateTime expiresAt, LocalDateTime now) {
        Objects.requireNonNull(now, "now must not be null");
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be in the future");
        }
    }

    private static void requireRateLimit(int rateLimitPerMinute) {
        if (rateLimitPerMinute < 1 || rateLimitPerMinute > 10_000) {
            throw new IllegalArgumentException("rateLimitPerMinute must be between 1 and 10000");
        }
    }

    private static Long requirePositive(Long value, String name) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private static String requireText(String value, String name, int maximumLength) {
        Objects.requireNonNull(value, name + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }
}
