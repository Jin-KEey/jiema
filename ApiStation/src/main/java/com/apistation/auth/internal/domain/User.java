package com.apistation.auth.internal.domain;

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
@Table(name = "sys_user")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 64)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(length = 64)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_type", nullable = false, length = 32)
    private UserType userType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private UserStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "real_name_status", nullable = false, length = 32)
    private RealNameStatus realNameStatus;

    @Column(name = "login_failed_count", nullable = false)
    private int loginFailedCount;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Column(name = "last_login_ip", length = 64)
    private String lastLoginIp;

    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(nullable = false)
    private boolean deleted;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected User() {
    }

    private User(String username, String passwordHash, String nickname) {
        this.username = requireText(username, "username");
        this.passwordHash = requireText(passwordHash, "passwordHash");
        this.nickname = nickname;
        this.userType = UserType.NORMAL;
        this.status = UserStatus.ACTIVE;
        this.realNameStatus = RealNameStatus.UNVERIFIED;
    }

    public static User register(String username, String passwordHash, String nickname) {
        return new User(username, passwordHash, nickname);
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

    public Long id() {
        return id;
    }

    public String username() {
        return username;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public String nickname() {
        return nickname;
    }

    public UserType userType() {
        return userType;
    }

    public UserStatus status() {
        return status;
    }

    public RealNameStatus realNameStatus() {
        return realNameStatus;
    }

    public LocalDateTime lockedUntil() {
        return lockedUntil;
    }

    public int loginFailedCount() {
        return loginFailedCount;
    }

    public LocalDateTime lastLoginAt() {
        return lastLoginAt;
    }

    public String lastLoginIp() {
        return lastLoginIp;
    }

    public long authVersion() {
        return authVersion;
    }

    public long version() {
        return version;
    }

    public boolean isDeleted() {
        return deleted;
    }

    public boolean releaseExpiredLock(LocalDateTime now) {
        if (status == UserStatus.LOCKED
                && lockedUntil != null
                && !lockedUntil.isAfter(now)) {
            status = UserStatus.ACTIVE;
            loginFailedCount = 0;
            lockedUntil = null;
            return true;
        }
        return false;
    }

    public boolean canLogin() {
        return status == UserStatus.ACTIVE && !deleted;
    }

    public void recordLoginFailure(LocalDateTime now, int maximumAttempts, int lockMinutes) {
        if (status != UserStatus.ACTIVE || deleted) {
            return;
        }
        loginFailedCount++;
        if (loginFailedCount >= maximumAttempts) {
            status = UserStatus.LOCKED;
            lockedUntil = now.plusMinutes(lockMinutes);
        }
    }

    public void recordLoginSuccess(LocalDateTime now, String clientIp) {
        loginFailedCount = 0;
        lockedUntil = null;
        lastLoginAt = now;
        lastLoginIp = clientIp;
    }

    public void changePasswordHash(String passwordHash) {
        this.passwordHash = requireText(passwordHash, "passwordHash");
        authVersion++;
        loginFailedCount = 0;
        lockedUntil = null;
    }

    public void updateNickname(String nickname) {
        this.nickname = nickname == null || nickname.isBlank() ? null : nickname.strip();
    }

    public void changeManagedStatus(UserStatus targetStatus) {
        Objects.requireNonNull(targetStatus, "targetStatus must not be null");
        if (targetStatus != UserStatus.ACTIVE && targetStatus != UserStatus.DISABLED) {
            throw new IllegalArgumentException("Managed status must be ACTIVE or DISABLED");
        }
        status = targetStatus;
        loginFailedCount = 0;
        lockedUntil = null;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime updatedAt() {
        return updatedAt;
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    public enum UserType {
        NORMAL,
        ADMIN,
        SYSTEM
    }

    public enum UserStatus {
        PENDING,
        ACTIVE,
        DISABLED,
        LOCKED
    }

    public enum RealNameStatus {
        UNVERIFIED,
        PENDING,
        VERIFIED,
        REJECTED
    }
}
