package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskEventStatus;
import com.apistation.risk.api.RiskLevel;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "risk_event")
public class RiskEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_no", nullable = false, length = 64, unique = true)
    private String eventNo;

    @Column(name = "rule_id")
    private Long ruleId;

    @Column(name = "user_id")
    private Long userId;

    @Column(name = "order_id")
    private Long orderId;

    @Column(name = "api_client_id")
    private Long apiClientId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 32)
    private RiskLevel riskLevel;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(name = "subject_type", length = 32)
    private String subjectType;

    @Column(name = "subject_value", length = 255)
    private String subjectValue;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detail_json", columnDefinition = "json")
    private String detailJson;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private RiskEventStatus status;

    @Column(name = "handled_by")
    private Long handledBy;

    @Column(name = "handled_at")
    private LocalDateTime handledAt;

    @Column(name = "handle_remark", length = 512)
    private String handleRemark;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected RiskEvent() {
    }

    private RiskEvent(
            String eventNo,
            Long ruleId,
            Long userId,
            Long apiClientId,
            String eventType,
            RiskLevel riskLevel,
            String action,
            String subjectType,
            String subjectValue,
            String detailJson,
            String clientIp,
            LocalDateTime now) {
        this.eventNo = requireText(eventNo, "eventNo", 64);
        this.ruleId = requirePositive(ruleId, "ruleId");
        this.userId = optionalPositive(userId, "userId");
        this.apiClientId = optionalPositive(apiClientId, "apiClientId");
        this.eventType = requireText(eventType, "eventType", 64);
        this.riskLevel = Objects.requireNonNullElse(riskLevel, RiskLevel.MEDIUM);
        this.action = requireText(action, "action", 32);
        this.subjectType = requireText(subjectType, "subjectType", 32);
        this.subjectValue = requireText(subjectValue, "subjectValue", 255);
        this.detailJson = requireText(detailJson, "detailJson", 4096);
        this.clientIp = normalizeOptional(clientIp, 64);
        this.status = RiskEventStatus.OPEN;
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    public static RiskEvent rateLimitExceeded(
            String eventNo,
            Long ruleId,
            Long userId,
            Long apiClientId,
            RiskLevel riskLevel,
            String subjectType,
            String subjectValue,
            String detailJson,
            String clientIp,
            LocalDateTime now) {
        return new RiskEvent(
                eventNo, ruleId, userId, apiClientId, "RATE_LIMIT_EXCEEDED", riskLevel,
                RiskRule.LIMIT_ACTION,
                subjectType, subjectValue, detailJson, clientIp, now);
    }

    public static RiskEvent blacklistMatched(
            String eventNo,
            Long ruleId,
            Long userId,
            Long apiClientId,
            RiskLevel riskLevel,
            String subjectType,
            String subjectValue,
            String detailJson,
            String clientIp,
            LocalDateTime now) {
        return new RiskEvent(
                eventNo, ruleId, userId, apiClientId, "BLACKLIST_MATCHED", riskLevel,
                RiskRule.REJECT_ACTION,
                subjectType, subjectValue, detailJson, clientIp, now);
    }

    public void resolve(
            RiskEventStatus targetStatus,
            Long operatorId,
            String remark,
            LocalDateTime now) {
        RiskEventStatus target = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
        if (status != RiskEventStatus.OPEN
                || (target != RiskEventStatus.HANDLED && target != RiskEventStatus.IGNORED)) {
            throw new IllegalStateException("risk event transition is invalid");
        }
        status = target;
        handledBy = requirePositive(operatorId, "operatorId");
        handledAt = Objects.requireNonNull(now, "now must not be null");
        handleRemark = requireText(remark, "remark", 512);
        updatedAt = now;
    }

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = Objects.requireNonNullElse(createdAt, now);
        updatedAt = Objects.requireNonNullElse(updatedAt, now);
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public String eventNo() { return eventNo; }
    public Long ruleId() { return ruleId; }
    public Long userId() { return userId; }
    public Long apiClientId() { return apiClientId; }
    public String eventType() { return eventType; }
    public RiskLevel riskLevel() { return riskLevel; }
    public String action() { return action; }
    public String subjectType() { return subjectType; }
    public String subjectValue() { return subjectValue; }
    public String detailJson() { return detailJson; }
    public String clientIp() { return clientIp; }
    public RiskEventStatus status() { return status; }
    public Long handledBy() { return handledBy; }
    public LocalDateTime handledAt() { return handledAt; }
    public String handleRemark() { return handleRemark; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private static Long requirePositive(Long value, String name) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private static Long optionalPositive(Long value, String name) {
        return value == null ? null : requirePositive(value, name);
    }

    private static String requireText(String value, String name, int maximumLength) {
        Objects.requireNonNull(value, name + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maximumLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        return normalized.length() <= maximumLength ? normalized : null;
    }
}
