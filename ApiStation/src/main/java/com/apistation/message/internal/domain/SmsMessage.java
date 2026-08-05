package com.apistation.message.internal.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sms_message")
public class SmsMessage {

    private static final String FIXED_MASK = "短信内容已加密";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "number_id", nullable = false, updatable = false)
    private Long numberId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "external_message_id", length = 128, updatable = false)
    private String externalMessageId;

    @Column(name = "dedup_key", nullable = false, length = 64, updatable = false)
    private String dedupKey;

    @Column(name = "content_ciphertext", nullable = false, columnDefinition = "TEXT", updatable = false)
    private String contentCiphertext;

    @Column(name = "content_key_version", nullable = false, length = 64, updatable = false)
    private String contentKeyVersion;

    @Column(name = "content_masked", length = 512, updatable = false)
    private String contentMasked;

    @Column(name = "content_hash", nullable = false, length = 64, updatable = false)
    private String contentHash;

    @Column(name = "verification_code_ciphertext", columnDefinition = "TEXT", updatable = false)
    private String verificationCodeCiphertext;

    @Column(name = "verification_code_key_version", length = 64, updatable = false)
    private String verificationCodeKeyVersion;

    @Column(name = "verification_code_masked", length = 32, updatable = false)
    private String verificationCodeMasked;

    @Column(name = "received_at", nullable = false, updatable = false)
    private LocalDateTime receivedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected SmsMessage() {
    }

    private SmsMessage(
            Long orderId,
            Long numberId,
            Long providerId,
            String externalMessageId,
            String dedupKey,
            String contentCiphertext,
            String contentKeyVersion,
            String contentHash,
            String verificationCodeCiphertext,
            String verificationCodeKeyVersion,
            LocalDateTime receivedAt,
            LocalDateTime createdAt) {
        this.orderId = positive(orderId, "orderId");
        this.numberId = positive(numberId, "numberId");
        this.providerId = positive(providerId, "providerId");
        this.externalMessageId = text(externalMessageId, "externalMessageId", 128);
        this.dedupKey = exactHex(contentHashOrKey(dedupKey, "dedupKey"), "dedupKey");
        this.contentCiphertext = ciphertext(contentCiphertext, "contentCiphertext");
        this.contentKeyVersion = keyVersion(contentKeyVersion, "contentKeyVersion");
        this.contentMasked = FIXED_MASK;
        this.contentHash = exactHex(contentHashOrKey(contentHash, "contentHash"), "contentHash");
        if ((verificationCodeCiphertext == null) != (verificationCodeKeyVersion == null)) {
            throw new IllegalArgumentException("verification code protection is incomplete");
        }
        this.verificationCodeCiphertext = verificationCodeCiphertext == null
                ? null : ciphertext(verificationCodeCiphertext, "verificationCodeCiphertext");
        this.verificationCodeKeyVersion = verificationCodeKeyVersion == null
                ? null : keyVersion(verificationCodeKeyVersion, "verificationCodeKeyVersion");
        this.verificationCodeMasked = verificationCodeCiphertext == null ? null : "验证码已加密";
        this.receivedAt = Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static SmsMessage received(
            Long orderId,
            Long numberId,
            Long providerId,
            String externalMessageId,
            String dedupKey,
            String contentCiphertext,
            String contentKeyVersion,
            String contentHash,
            String verificationCodeCiphertext,
            String verificationCodeKeyVersion,
            LocalDateTime receivedAt,
            LocalDateTime createdAt) {
        return new SmsMessage(
                orderId, numberId, providerId, externalMessageId, dedupKey,
                contentCiphertext, contentKeyVersion, contentHash,
                verificationCodeCiphertext, verificationCodeKeyVersion,
                receivedAt, createdAt);
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public Long id() { return id; }
    public Long orderId() { return orderId; }
    public Long numberId() { return numberId; }
    public Long providerId() { return providerId; }
    public String externalMessageId() { return externalMessageId; }
    public String dedupKey() { return dedupKey; }
    public String contentCiphertext() { return contentCiphertext; }
    public String contentKeyVersion() { return contentKeyVersion; }
    public String contentMasked() { return contentMasked; }
    public String contentHash() { return contentHash; }
    public String verificationCodeCiphertext() { return verificationCodeCiphertext; }
    public String verificationCodeKeyVersion() { return verificationCodeKeyVersion; }
    public String verificationCodeMasked() { return verificationCodeMasked; }
    public LocalDateTime receivedAt() { return receivedAt; }
    public LocalDateTime createdAt() { return createdAt; }

    @Override
    public String toString() {
        return "SmsMessage[id=" + id
                + ", orderId=" + orderId
                + ", numberId=" + numberId
                + ", providerId=" + providerId
                + ", externalMessageId=" + externalMessageId
                + ", dedupKey=" + dedupKey
                + ", contentCiphertext=***, contentKeyVersion=" + contentKeyVersion
                + ", contentHash=" + contentHash
                + ", verificationCodeCiphertext=***, verificationCodeKeyVersion="
                + verificationCodeKeyVersion
                + ", receivedAt=" + receivedAt
                + ", createdAt=" + createdAt + "]";
    }

    private static Long positive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String text(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String contentHashOrKey(String value, String field) {
        return text(value, field, 64);
    }

    private static String exactHex(String value, String field) {
        if (!value.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalArgumentException(field + " must be a SHA-256 hex value");
        }
        return value.toLowerCase(java.util.Locale.ROOT);
    }

    private static String ciphertext(String value, String field) {
        String protectedValue = text(value, field, 65535);
        if (!(protectedValue.startsWith("v1:") || protectedValue.startsWith("v2:"))) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return protectedValue;
    }

    private static String keyVersion(String value, String field) {
        String version = text(value, field, 64);
        if (!version.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return version;
    }
}
