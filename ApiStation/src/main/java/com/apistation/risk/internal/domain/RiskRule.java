package com.apistation.risk.internal.domain;

import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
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
import java.util.Locale;
import java.util.Objects;

@Entity
@Table(name = "risk_rule")
public class RiskRule {

    public static final String RATE_LIMIT_TYPE = "RATE_LIMIT";
    public static final String LIMIT_ACTION = "LIMIT";
    public static final String BLACKLIST_TYPE = "BLACKLIST";
    public static final String REJECT_ACTION = "REJECT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_code", nullable = false, length = 64, unique = true)
    private String ruleCode;

    @Column(name = "rule_name", nullable = false, length = 128)
    private String ruleName;

    @Column(name = "rule_type", nullable = false, length = 64)
    private String ruleType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private RiskRuleScope scope;

    @Column(nullable = false)
    private int priority;

    @Column(nullable = false, length = 32)
    private String action;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "condition_json", nullable = false, columnDefinition = "json")
    private String conditionJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private RiskRuleStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected RiskRule() {
    }

    private RiskRule(
            String ruleCode,
            String ruleName,
            String ruleType,
            RiskRuleScope scope,
            int priority,
            String action,
            String conditionJson,
            RiskRuleStatus status,
            LocalDateTime now) {
        this.ruleCode = normalizeCode(ruleCode);
        this.ruleName = requireText(ruleName, "ruleName", 128);
        this.ruleType = requireText(ruleType, "ruleType", 64);
        this.scope = requireSupportedScope(scope);
        this.priority = requirePriority(priority);
        this.action = requireText(action, "action", 32);
        this.conditionJson = requireText(conditionJson, "conditionJson", 4096);
        this.status = Objects.requireNonNullElse(status, RiskRuleStatus.ACTIVE);
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    public static RiskRule create(
            String ruleCode,
            String ruleName,
            RiskRuleScope scope,
            int priority,
            String conditionJson,
            RiskRuleStatus status,
            LocalDateTime now) {
        return new RiskRule(
                ruleCode, ruleName, RATE_LIMIT_TYPE, scope, priority, LIMIT_ACTION,
                conditionJson, status, now);
    }

    public static RiskRule createBlacklist(
            String ruleCode,
            String ruleName,
            RiskRuleScope scope,
            int priority,
            String conditionJson,
            RiskRuleStatus status,
            LocalDateTime now) {
        return new RiskRule(
                ruleCode, ruleName, BLACKLIST_TYPE, scope, priority, REJECT_ACTION,
                conditionJson, status, now);
    }

    public void update(
            String ruleName,
            RiskRuleScope scope,
            int priority,
            String conditionJson,
            LocalDateTime now) {
        this.ruleName = requireText(ruleName, "ruleName", 128);
        this.scope = requireSupportedScope(scope);
        this.priority = requirePriority(priority);
        this.conditionJson = requireText(conditionJson, "conditionJson", 4096);
        this.updatedAt = Objects.requireNonNull(now, "now must not be null");
    }

    public void changeStatus(RiskRuleStatus targetStatus, LocalDateTime now) {
        RiskRuleStatus target = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
        if (target == status) {
            throw new IllegalStateException("risk rule status is unchanged");
        }
        status = target;
        updatedAt = Objects.requireNonNull(now, "now must not be null");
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
    public String ruleCode() { return ruleCode; }
    public String ruleName() { return ruleName; }
    public String ruleType() { return ruleType; }
    public RiskRuleScope scope() { return scope; }
    public int priority() { return priority; }
    public String action() { return action; }
    public String conditionJson() { return conditionJson; }
    public RiskRuleStatus status() { return status; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private static String normalizeCode(String value) {
        String code = requireText(value, "ruleCode", 64).toUpperCase(Locale.ROOT);
        if (!code.matches("[A-Z][A-Z0-9_-]{2,63}")) {
            throw new IllegalArgumentException("ruleCode is invalid");
        }
        return code;
    }

    private static RiskRuleScope requireSupportedScope(RiskRuleScope scope) {
        Objects.requireNonNull(scope, "scope must not be null");
        if (scope == RiskRuleScope.PRODUCT) {
            throw new IllegalArgumentException("PRODUCT risk scope is not supported");
        }
        return scope;
    }

    private static int requirePriority(int value) {
        if (value < 0 || value > 10_000) {
            throw new IllegalArgumentException("priority must be between 0 and 10000");
        }
        return value;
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
}
