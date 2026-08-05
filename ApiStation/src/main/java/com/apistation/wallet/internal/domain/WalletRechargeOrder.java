package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "wallet_recharge_order")
public class WalletRechargeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recharge_no", nullable = false, length = 64, unique = true, updatable = false)
    private String rechargeNo;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private Long accountId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32, updatable = false)
    private WalletRechargeChannel channel;

    @Column(name = "external_trade_no", length = 128, updatable = false)
    private String externalTradeNo;

    @Column(name = "idempotency_key", nullable = false, length = 128, updatable = false)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WalletRechargeStatus status;

    @Column(name = "paid_at")
    private LocalDateTime paidAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Column(length = 512)
    private String remark;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected WalletRechargeOrder() {
    }

    private WalletRechargeOrder(
            String rechargeNo,
            Long userId,
            Long accountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey) {
        this.rechargeNo = requireText(rechargeNo, 64, "rechargeNo");
        if (userId == null || userId <= 0 || accountId == null || accountId <= 0) {
            throw new IllegalArgumentException("userId and accountId must be positive");
        }
        this.userId = userId;
        this.accountId = accountId;
        this.amount = normalizeAmount(amount);
        this.currency = requireCurrency(currency);
        this.channel = WalletRechargeChannel.TEST;
        this.idempotencyKey = requireText(idempotencyKey, 128, "idempotencyKey");
        this.status = WalletRechargeStatus.PENDING;
        this.remark = "TEST 模拟充值";
    }

    public static WalletRechargeOrder createTest(
            String rechargeNo,
            Long userId,
            Long accountId,
            BigDecimal amount,
            String currency,
            String idempotencyKey) {
        return new WalletRechargeOrder(
                rechargeNo, userId, accountId, amount, currency, idempotencyKey);
    }

    public void markPaid(LocalDateTime paymentTime) {
        LocalDateTime requiredPaymentTime = Objects.requireNonNull(
                paymentTime, "paymentTime must not be null");
        transitionFromPending(WalletRechargeStatus.PAID);
        paidAt = requiredPaymentTime;
    }

    public void close() {
        transitionFromPending(WalletRechargeStatus.CLOSED);
    }

    public void fail() {
        transitionFromPending(WalletRechargeStatus.FAILED);
    }

    public boolean matchesTestRequest(BigDecimal requestedAmount, String requestedCurrency) {
        return channel == WalletRechargeChannel.TEST
                && amount.compareTo(requestedAmount) == 0
                && currency.equals(requestedCurrency);
    }

    @PrePersist
    void onCreate() {
        validateState();
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        validateState();
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public String rechargeNo() { return rechargeNo; }
    public Long userId() { return userId; }
    public Long accountId() { return accountId; }
    public BigDecimal amount() { return amount; }
    public String currency() { return currency; }
    public WalletRechargeChannel channel() { return channel; }
    public String externalTradeNo() { return externalTradeNo; }
    public String idempotencyKey() { return idempotencyKey; }
    public WalletRechargeStatus status() { return status; }
    public LocalDateTime paidAt() { return paidAt; }
    public LocalDateTime expiresAt() { return expiresAt; }
    public String remark() { return remark; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private void transitionFromPending(WalletRechargeStatus target) {
        if (status != WalletRechargeStatus.PENDING) {
            throw new IllegalStateException(
                    "recharge order cannot transition from " + status + " to " + target);
        }
        status = target;
    }

    private void validateState() {
        if (status == null) {
            throw new IllegalStateException("recharge status must not be null");
        }
        if (status == WalletRechargeStatus.PAID && paidAt == null) {
            throw new IllegalStateException("paid recharge order must have paidAt");
        }
        if (status != WalletRechargeStatus.PAID && paidAt != null) {
            throw new IllegalStateException("unpaid recharge order must not have paidAt");
        }
    }

    private static BigDecimal normalizeAmount(BigDecimal value) {
        Objects.requireNonNull(value, "amount must not be null");
        try {
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() <= 0
                    || normalized.precision() - normalized.scale() > 15) {
                throw new IllegalArgumentException("amount is outside DECIMAL(19,4)");
            }
            return normalized;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("amount supports at most four decimal places", exception);
        }
    }

    private static String requireCurrency(String value) {
        String currency = requireText(value, 3, "currency");
        if (!currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("currency must contain three uppercase letters");
        }
        return currency;
    }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " has invalid length");
        }
        return normalized;
    }
}
