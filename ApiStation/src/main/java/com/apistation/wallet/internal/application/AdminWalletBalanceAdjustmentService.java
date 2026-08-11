package com.apistation.wallet.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletBalanceChange;
import com.apistation.wallet.internal.domain.WalletBalanceException;
import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class AdminWalletBalanceAdjustmentService {

    public static final String WALLET_BALANCE_ADJUST = "WALLET_BALANCE_ADJUST";

    private final WalletAccountRepository walletAccountRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final WalletPostingLockRepository postingLockRepository;
    private final OperationAuditWriter operationAuditWriter;

    public AdminWalletBalanceAdjustmentService(
            WalletAccountRepository walletAccountRepository,
            WalletTransactionRepository walletTransactionRepository,
            WalletPostingLockRepository postingLockRepository,
            OperationAuditWriter operationAuditWriter) {
        this.walletAccountRepository = walletAccountRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.postingLockRepository = postingLockRepository;
        this.operationAuditWriter = operationAuditWriter;
    }

    @Transactional
    public WalletAccountItem adjust(AdminWalletBalanceAdjustmentCommand command) {
        if (command == null || command.accountId() == null || command.accountId() <= 0
                || command.operatorId() == null || command.operatorId() <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        AdminWalletBalanceAdjustmentOperation operation = parseOperation(command.operation());
        String reason = normalizeReason(command.reason());
        String idempotencyKey = normalizeRequired(command.idempotencyKey(), 128);
        if (!postingLockRepository.lockUserForAccount(command.accountId())) {
            throw new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND);
        }
        WalletAccount account = walletAccountRepository.findById(command.accountId())
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
        WalletTransaction replay = walletTransactionRepository
                .findByUserIdAndIdempotencyKey(account.userId(), idempotencyKey)
                .orElse(null);
        if (replay != null) {
            if (replay.accountId().equals(account.id()) && replay.type() == WalletTransactionType.ADJUST) {
                return WalletAccountItem.from(account);
            }
            throw new BusinessException(WalletErrorCode.IDEMPOTENCY_CONFLICT);
        }

        BigDecimal before = account.availableBalance();
        BigDecimal delta = operation == AdminWalletBalanceAdjustmentOperation.ZERO
                ? before.negate()
                : normalizeAmount(command.amount());
        if (delta.signum() == 0) {
            auditSuccess(account, operation, before, before, reason, command);
            return WalletAccountItem.from(account);
        }

        WalletBalanceChange change;
        try {
            change = account.adjustAvailable(delta);
            walletAccountRepository.save(account);
        } catch (WalletBalanceException exception) {
            auditFailure(account, operation, before, reason, command, exception);
            throw mapBalanceFailure(exception);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_STATE_CONFLICT);
        }

        BigDecimal amount = delta.abs().setScale(4, RoundingMode.UNNECESSARY);
        WalletTransaction transaction = WalletTransaction.create(
                "WT" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT),
                account,
                WalletTransactionType.ADJUST,
                "ADMIN_BALANCE_" + account.id(),
                delta.signum() > 0 ? WalletTransactionDirection.IN : WalletTransactionDirection.OUT,
                amount,
                change,
                idempotencyKey,
                null,
                reason);
        try {
            walletTransactionRepository.append(transaction);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_STATE_CONFLICT);
        }
        auditSuccess(account, operation, before, account.availableBalance(), reason, command);
        return WalletAccountItem.from(account);
    }

    private void auditSuccess(WalletAccount account, AdminWalletBalanceAdjustmentOperation operation,
                              BigDecimal before, BigDecimal after, String reason,
                              AdminWalletBalanceAdjustmentCommand command) {
        operationAuditWriter.recordSuccess(auditCommand(account, operation, before, after, reason, command));
    }

    private void auditFailure(WalletAccount account, AdminWalletBalanceAdjustmentOperation operation,
                              BigDecimal before, String reason,
                              AdminWalletBalanceAdjustmentCommand command, WalletBalanceException exception) {
        Map<String, String> details = details(account, operation, before, before, reason);
        details.put("errorCode", mapBalanceFailure(exception).errorCode().code());
        operationAuditWriter.recordFailureSafely(new OperationAuditCommand(
                command.operatorId(), "ADMIN", "WALLET", WALLET_BALANCE_ADJUST,
                "WALLET_ACCOUNT", String.valueOf(account.id()), details,
                command.clientIp(), command.traceId()));
    }

    private OperationAuditCommand auditCommand(WalletAccount account, AdminWalletBalanceAdjustmentOperation operation,
                                               BigDecimal before, BigDecimal after, String reason,
                                               AdminWalletBalanceAdjustmentCommand command) {
        return new OperationAuditCommand(
                command.operatorId(), "ADMIN", "WALLET", WALLET_BALANCE_ADJUST,
                "WALLET_ACCOUNT", String.valueOf(account.id()),
                details(account, operation, before, after, reason),
                command.clientIp(), command.traceId());
    }

    private static Map<String, String> details(WalletAccount account, AdminWalletBalanceAdjustmentOperation operation,
                                               BigDecimal before, BigDecimal after, String reason) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("userId", String.valueOf(account.userId()));
        details.put("currency", account.currency());
        details.put("operation", operation.name());
        details.put("amount", after.subtract(before).abs().toPlainString());
        details.put("previousAvailable", before.toPlainString());
        details.put("currentAvailable", after.toPlainString());
        details.put("reason", reason);
        return details;
    }

    private static AdminWalletBalanceAdjustmentOperation parseOperation(String value) {
        try {
            return AdminWalletBalanceAdjustmentOperation.valueOf(normalizeRequired(value, 16).toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
    }

    private static BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null) throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        try {
            BigDecimal normalized = amount.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() <= 0 || normalized.precision() - normalized.scale() > 15) {
                throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
            }
            return normalized;
        } catch (ArithmeticException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
    }

    private static String normalizeReason(String value) {
        String normalized = normalizeRequired(value, 255)
                .replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        if (normalized.isBlank()) throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        return normalized;
    }

    private static String normalizeRequired(String value, int maxLength) {
        if (value == null || value.isBlank() || value.strip().length() > maxLength) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        return value.strip();
    }

    private static BusinessException mapBalanceFailure(WalletBalanceException exception) {
        return switch (exception.failure()) {
            case ACCOUNT_UNAVAILABLE -> new BusinessException(WalletErrorCode.ACCOUNT_UNAVAILABLE);
            case INSUFFICIENT_AVAILABLE -> new BusinessException(WalletErrorCode.INSUFFICIENT_AVAILABLE_BALANCE);
            case INSUFFICIENT_FROZEN -> new BusinessException(WalletErrorCode.INSUFFICIENT_FROZEN_BALANCE);
            case BALANCE_LIMIT_EXCEEDED -> new BusinessException(WalletErrorCode.BALANCE_LIMIT_EXCEEDED);
        };
    }
}
