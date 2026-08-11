package com.apistation.auth.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "sys_login_log")
public class LoginAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id")
    private Long userId;

    @Column(length = 64)
    private String username;

    @Column(nullable = false, length = 32)
    private String result;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "client_ip", length = 64)
    private String clientIp;

    @Column(name = "user_agent", length = 512)
    private String userAgent;

    @Column(name = "trace_id", length = 64)
    private String traceId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected LoginAudit() {
    }

    private LoginAudit(
            Long userId,
            String username,
            String result,
            String failureReason,
            String clientIp,
            String userAgent,
            String traceId) {
        this.userId = userId;
        this.username = username;
        this.result = result;
        this.failureReason = failureReason;
        this.clientIp = clientIp;
        this.userAgent = userAgent;
        this.traceId = traceId;
    }

    public static LoginAudit success(
            Long userId,
            String username,
            String clientIp,
            String userAgent,
            String traceId) {
        return new LoginAudit(userId, username, "SUCCESS", null, clientIp, userAgent, traceId);
    }

    public static LoginAudit failure(
            Long userId,
            String username,
            String result,
            String failureReason,
            String clientIp,
            String userAgent,
            String traceId) {
        return new LoginAudit(
                userId,
                username,
                result,
                failureReason,
                clientIp,
                userAgent,
                traceId);
    }

    @PrePersist
    void onCreate() {
        createdAt = LocalDateTime.now();
    }

    public Long id() {
        return id;
    }

    public String result() {
        return result;
    }

    public String failureReason() {
        return failureReason;
    }

    public String clientIp() {
        return clientIp;
    }

    public String userAgent() {
        return userAgent;
    }

    public String traceId() {
        return traceId;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }
}
