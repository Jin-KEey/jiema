package com.apistation.wallet.internal.domain;

import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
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
@Table(name = "wallet_account")
public class WalletAccount {

    private static final BigDecimal ZERO_BALANCE = new BigDecimal("0.0000");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "available_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal availableBalance;

    @Column(name = "frozen_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal frozenBalance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private WalletStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected WalletAccount() {
    }

    private WalletAccount(Long userId, String currency) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
        this.userId = userId;
        this.currency = requireCurrency(currency);
        this.availableBalance = ZERO_BALANCE;
        this.frozenBalance = ZERO_BALANCE;
        this.status = WalletStatus.ACTIVE;
    }

    public static WalletAccount create(Long userId, String currency) {
        return new WalletAccount(userId, currency);
    }

    public void changeStatus(WalletStatus targetStatus) {
        status = Objects.requireNonNull(targetStatus, "targetStatus must not be null");
    }

    public WalletBalanceChange apply(WalletTransactionType type, BigDecimal amount) {
        Objects.requireNonNull(type, "type must not be null");
        BigDecimal normalizedAmount = normalizeAmount(amount);
        if (status != WalletStatus.ACTIVE) {
            throw new WalletBalanceException(WalletBalanceFailure.ACCOUNT_UNAVAILABLE);
        }
        BigDecimal availableBefore = availableBalance;
        BigDecimal frozenBefore = frozenBalance;
        switch (type) {
            case RECHARGE, REFUND -> availableBalance = add(availableBalance, normalizedAmount);
            case FREEZE -> {
                requireSufficient(availableBalance, normalizedAmount, WalletBalanceFailure.INSUFFICIENT_AVAILABLE);
                availableBalance = availableBalance.subtract(normalizedAmount);
                frozenBalance = add(frozenBalance, normalizedAmount);
            }
            case DEBIT -> {
                requireSufficient(frozenBalance, normalizedAmount, WalletBalanceFailure.INSUFFICIENT_FROZEN);
                frozenBalance = frozenBalance.subtract(normalizedAmount);
            }
            case UNFREEZE -> {
                requireSufficient(frozenBalance, normalizedAmount, WalletBalanceFailure.INSUFFICIENT_FROZEN);
                frozenBalance = frozenBalance.subtract(normalizedAmount);
                availableBalance = add(availableBalance, normalizedAmount);
            }
            case ADJUST -> throw new IllegalArgumentException("ADJUST is not supported by the standard ledger");
        }
        validateBalances();
        return new WalletBalanceChange(
                availableBefore,
                availableBalance,
                frozenBefore,
                frozenBalance);
    }

    /**
     * Applies an administrator adjustment to the available balance while
     * preserving the normal wallet invariants. The delta may be positive or
     * negative; frozen funds are intentionally never changed by this method.
     */
    public WalletBalanceChange adjustAvailable(BigDecimal delta) {
        Objects.requireNonNull(delta, "delta must not be null");
        if (status != WalletStatus.ACTIVE) {
            throw new WalletBalanceException(WalletBalanceFailure.ACCOUNT_UNAVAILABLE);
        }
        BigDecimal normalized;
        try {
            normalized = delta.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() == 0) {
                return new WalletBalanceChange(
                        availableBalance,
                        availableBalance,
                        frozenBalance,
                        frozenBalance);
            }
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("delta supports at most four decimal places", exception);
        }
        BigDecimal availableBefore = availableBalance;
        BigDecimal next = availableBalance.add(normalized);
        if (next.signum() < 0) {
            throw new WalletBalanceException(WalletBalanceFailure.INSUFFICIENT_AVAILABLE);
        }
        if (next.precision() > 19) {
            throw new WalletBalanceException(WalletBalanceFailure.BALANCE_LIMIT_EXCEEDED);
        }
        availableBalance = next.setScale(4, RoundingMode.UNNECESSARY);
        validateBalances();
        return new WalletBalanceChange(
                availableBefore,
                availableBalance,
                frozenBalance,
                frozenBalance);
    }

    @PrePersist
    void onCreate() {
        validateBalances();
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        validateBalances();
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public Long userId() { return userId; }
    public String currency() { return currency; }
    public BigDecimal availableBalance() { return availableBalance; }
    public BigDecimal frozenBalance() { return frozenBalance; }
    public WalletStatus status() { return status; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private void validateBalances() {
        if (availableBalance == null || frozenBalance == null
                || availableBalance.signum() < 0 || frozenBalance.signum() < 0) {
            throw new IllegalStateException("wallet balances must not be negative");
        }
        requireSupportedBalance(availableBalance);
        requireSupportedBalance(frozenBalance);
    }

    private static BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        try {
            BigDecimal normalized = amount.setScale(4, RoundingMode.UNNECESSARY);
            requireSupportedBalance(normalized);
            return normalized;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("amount supports at most four decimal places", exception);
        }
    }

    private static BigDecimal add(BigDecimal balance, BigDecimal amount) {
        BigDecimal result = balance.add(amount);
        if (result.precision() > 19) {
            throw new WalletBalanceException(WalletBalanceFailure.BALANCE_LIMIT_EXCEEDED);
        }
        return result;
    }

    private static void requireSufficient(
            BigDecimal balance,
            BigDecimal amount,
            WalletBalanceFailure failure) {
        if (balance.compareTo(amount) < 0) {
            throw new WalletBalanceException(failure);
        }
    }

    private static void requireSupportedBalance(BigDecimal balance) {
        if (balance.scale() > 4 || balance.precision() - balance.scale() > 15) {
            throw new WalletBalanceException(WalletBalanceFailure.BALANCE_LIMIT_EXCEEDED);
        }
    }

    private static String requireCurrency(String value) {
        Objects.requireNonNull(value, "currency must not be null");
        String normalized = value.strip();
        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("currency must contain three uppercase letters");
        }
        return normalized;
    }
}
