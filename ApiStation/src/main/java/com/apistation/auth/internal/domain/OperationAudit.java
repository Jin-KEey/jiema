package com.apistation.auth.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sys_operation_log")
public class OperationAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "operator_id")
    private Long operatorId;

    @Column(name = "operator_type", nullable = false, length = 32)
    private String operatorType;

    @Column(nullable = false, length = 64)
    private String module;

    @Column(nullable = false, length = 128)
    private String operation;

    @Column(name = "target_type", length = 64)
    private String targetType;

    @Column(name = "target_id", length = 128)
    private String targetId;

    @Column(nullable = false, length = 32)
    private String result;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detail_json", columnDefinition = "json")
    private String detailJson;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected OperationAudit() {
    }

    private OperationAudit(
            Long operatorId,
            String operatorType,
            String module,
            String operation,
            String targetType,
            String targetId,
            String result,
            String detailJson,
            String clientIp,
            String traceId) {
        this.operatorId = operatorId;
        this.operatorType = requireText(operatorType, "operatorType");
        this.module = requireText(module, "module");
        this.operation = requireText(operation, "operation");
        this.targetType = targetType;
        this.targetId = targetId;
        this.result = requireText(result, "result");
        this.detailJson = detailJson;
        this.clientIp = clientIp;
        this.traceId = traceId;
    }

    public static OperationAudit create(
            Long operatorId,
            String operatorType,
            String module,
            String operation,
            String targetType,
            String targetId,
            String result,
            String detailJson,
            String clientIp,
            String traceId) {
        return new OperationAudit(
                operatorId,
                operatorType,
                module,
                operation,
                targetType,
                targetId,
                result,
                detailJson,
                clientIp,
                traceId);
    }

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public Long id() {
        return id;
    }

    public Long operatorId() {
        return operatorId;
    }

    public String operatorType() {
        return operatorType;
    }

    public String module() {
        return module;
    }

    public String operation() {
        return operation;
    }

    public String targetType() {
        return targetType;
    }

    public String targetId() {
        return targetId;
    }

    public String result() {
        return result;
    }

    public String detailJson() {
        return detailJson;
    }

    public String clientIp() {
        return clientIp;
    }

    public String traceId() {
        return traceId;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
