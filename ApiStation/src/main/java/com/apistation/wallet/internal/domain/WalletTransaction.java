package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "wallet_transaction")
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_no", nullable = false, length = 64, unique = true, updatable = false)
    private String transactionNo;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "biz_type", nullable = false, length = 32, updatable = false)
    private WalletTransactionType type;

    @Column(name = "biz_no", nullable = false, length = 64, updatable = false)
    private String bizNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16, updatable = false)
    private WalletTransactionDirection direction;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Column(name = "available_before", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal availableBefore;

    @Column(name = "available_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal availableAfter;

    @Column(name = "frozen_before", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal frozenBefore;

    @Column(name = "frozen_after", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal frozenAfter;

    @Column(name = "idempotency_key", nullable = false, length = 128, updatable = false)
    private String idempotencyKey;

    @Column(name = "reference_transaction_no", length = 64, updatable = false)
    private String referenceTransactionNo;

    @Column(length = 512, updatable = false)
    private String remark;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected WalletTransaction() {
    }

    private WalletTransaction(
            String transactionNo,
            Long accountId,
            Long userId,
            WalletTransactionType type,
            String bizNo,
            WalletTransactionDirection direction,
            BigDecimal amount,
            String currency,
            WalletBalanceChange change,
            String idempotencyKey,
            String referenceTransactionNo,
            String remark) {
        this.transactionNo = Objects.requireNonNull(transactionNo);
        this.accountId = Objects.requireNonNull(accountId);
        this.userId = Objects.requireNonNull(userId);
        this.type = Objects.requireNonNull(type);
        this.bizNo = Objects.requireNonNull(bizNo);
        this.direction = Objects.requireNonNull(direction);
        this.amount = Objects.requireNonNull(amount);
        this.currency = Objects.requireNonNull(currency);
        this.availableBefore = change.availableBefore();
        this.availableAfter = change.availableAfter();
        this.frozenBefore = change.frozenBefore();
        this.frozenAfter = change.frozenAfter();
        this.idempotencyKey = Objects.requireNonNull(idempotencyKey);
        this.referenceTransactionNo = referenceTransactionNo;
        this.remark = remark;
    }

    public static WalletTransaction create(
            String transactionNo,
            WalletAccount account,
            WalletTransactionType type,
            String bizNo,
            WalletTransactionDirection direction,
            BigDecimal amount,
            WalletBalanceChange change,
            String idempotencyKey,
            String referenceTransactionNo,
            String remark) {
        return new WalletTransaction(
                transactionNo,
                account.id(),
                account.userId(),
                type,
                bizNo,
                direction,
                amount,
                account.currency(),
                change,
                idempotencyKey,
                referenceTransactionNo,
                remark);
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public Long id() { return id; }
    public String transactionNo() { return transactionNo; }
    public Long accountId() { return accountId; }
    public Long userId() { return userId; }
    public WalletTransactionType type() { return type; }
    public String bizNo() { return bizNo; }
    public WalletTransactionDirection direction() { return direction; }
    public BigDecimal amount() { return amount; }
    public String currency() { return currency; }
    public BigDecimal availableBefore() { return availableBefore; }
    public BigDecimal availableAfter() { return availableAfter; }
    public BigDecimal frozenBefore() { return frozenBefore; }
    public BigDecimal frozenAfter() { return frozenAfter; }
    public String idempotencyKey() { return idempotencyKey; }
    public String referenceTransactionNo() { return referenceTransactionNo; }
    public String remark() { return remark; }
    public LocalDateTime createdAt() { return createdAt; }
}
