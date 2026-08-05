package com.apistation.openapi.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "api_request_log")
public class ApiRequestLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "trace_id", nullable = false, length = 64, unique = true)
    private String traceId;

    @Column(name = "request_id", length = 128)
    private String requestId;

    @Column(name = "api_client_id")
    private Long apiClientId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "idempotency_key", length = 128)
    private String idempotencyKey;

    @Column(name = "http_method", nullable = false, length = 16)
    private String httpMethod;

    @Column(name = "request_path", nullable = false, length = 512)
    private String requestPath;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Column(name = "http_status", nullable = false)
    private int httpStatus;

    @Column(name = "business_code", length = 64)
    private String businessCode;

    @Column(nullable = false)
    private boolean success;

    @Column(name = "duration_ms")
    private Long durationMillis;

    @Column(name = "request_hash", length = 64)
    private String requestHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected ApiRequestLog() {
    }

    private ApiRequestLog(
            String traceId,
            String requestId,
            Long apiClientId,
            Long userId,
            String httpMethod,
            String requestPath,
            String clientIp,
            int httpStatus,
            String businessCode,
            boolean success,
            long durationMillis,
            String requestHash,
            LocalDateTime createdAt) {
        this.traceId = requireText(traceId, "traceId", 64);
        this.requestId = optionalText(requestId, "requestId", 128);
        this.apiClientId = requirePositive(apiClientId, "apiClientId");
        this.userId = requirePositive(userId, "userId");
        this.httpMethod = requireText(httpMethod, "httpMethod", 16);
        this.requestPath = requireText(requestPath, "requestPath", 512);
        this.clientIp = optionalText(clientIp, "clientIp", 64);
        if (httpStatus < 100 || httpStatus > 599 || durationMillis < 0) {
            throw new IllegalArgumentException("HTTP request log metrics are invalid");
        }
        this.httpStatus = httpStatus;
        this.businessCode = optionalText(businessCode, "businessCode", 64);
        this.success = success;
        this.durationMillis = durationMillis;
        this.requestHash = optionalHash(requestHash);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static ApiRequestLog create(
            String traceId,
            String requestId,
            Long apiClientId,
            Long userId,
            String httpMethod,
            String requestPath,
            String clientIp,
            int httpStatus,
            String businessCode,
            boolean success,
            long durationMillis,
            String requestHash,
            LocalDateTime createdAt) {
        return new ApiRequestLog(
                traceId, requestId, apiClientId, userId, httpMethod, requestPath,
                clientIp, httpStatus, businessCode, success, durationMillis,
                requestHash, createdAt);
    }

    public Long id() { return id; }
    public String traceId() { return traceId; }
    public String requestId() { return requestId; }
    public Long apiClientId() { return apiClientId; }
    public Long userId() { return userId; }
    public String httpMethod() { return httpMethod; }
    public String requestPath() { return requestPath; }
    public String clientIp() { return clientIp; }
    public int httpStatus() { return httpStatus; }
    public String businessCode() { return businessCode; }
    public boolean success() { return success; }
    public Long durationMillis() { return durationMillis; }
    public String requestHash() { return requestHash; }
    public LocalDateTime createdAt() { return createdAt; }

    private static Long requirePositive(Long value, String name) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private static String requireText(String value, String name, int maximumLength) {
        String normalized = optionalText(value, name, maximumLength);
        if (normalized == null) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }

    private static String optionalText(String value, String name, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maximumLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    private static String optionalHash(String value) {
        String normalized = optionalText(value, "requestHash", 64);
        if (normalized != null && !normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("requestHash is invalid");
        }
        return normalized;
    }
}
