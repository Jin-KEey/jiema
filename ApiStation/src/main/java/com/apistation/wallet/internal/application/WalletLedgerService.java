package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletBalanceChange;
import com.apistation.wallet.internal.domain.WalletBalanceException;
import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class WalletLedgerService implements WalletLedger {

    private static final Logger log = LoggerFactory.getLogger(WalletLedgerService.class);
    private static final Set<WalletTransactionType> FREEZE_CONSUMERS =
            Set.of(WalletTransactionType.DEBIT, WalletTransactionType.UNFREEZE);
    private static final Set<WalletTransactionType> DEBIT_REVERSALS =
            Set.of(WalletTransactionType.REFUND);

    private final WalletAccountRepository walletAccountRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final WalletPostingLockRepository postingLockRepository;

    public WalletLedgerService(
            WalletAccountRepository walletAccountRepository,
            WalletTransactionRepository walletTransactionRepository,
            WalletPostingLockRepository postingLockRepository) {
        this.walletAccountRepository = walletAccountRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.postingLockRepository = postingLockRepository;
    }

    @Override
    @Transactional
    public WalletPostingResult post(WalletPostingCommand command) {
        NormalizedPosting posting = normalize(command);
        if (!postingLockRepository.lockUser(posting.userId())) {
            throw new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND);
        }
        WalletTransaction existing = walletTransactionRepository
                .findByUserIdAndIdempotencyKey(posting.userId(), posting.idempotencyKey())
                .orElse(null);
        if (existing != null) {
            return replay(existing, posting);
        }

        WalletAccount account = walletAccountRepository
                .findByUserIdAndCurrency(posting.userId(), posting.currency())
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
        validateReference(account, posting);

        WalletBalanceChange change;
        try {
            change = account.apply(posting.type(), posting.amount());
            walletAccountRepository.save(account);
        } catch (WalletBalanceException exception) {
            throw mapBalanceFailure(exception);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_STATE_CONFLICT);
        }

        WalletTransaction transaction = WalletTransaction.create(
                nextTransactionNo(),
                account,
                posting.type(),
                posting.bizNo(),
                directionFor(posting.type()),
                posting.amount(),
                change,
                posting.idempotencyKey(),
                posting.referenceTransactionNo(),
                posting.remark());
        try {
            walletTransactionRepository.append(transaction);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_STATE_CONFLICT);
        }
        log.info(
                "wallet_transaction_posted transaction_no={} user_id={} account_id={} type={} amount={} currency={}",
                transaction.transactionNo(),
                transaction.userId(),
                transaction.accountId(),
                transaction.type(),
                transaction.amount(),
                transaction.currency());
        return toResult(transaction, false);
    }

    private WalletPostingResult replay(WalletTransaction existing, NormalizedPosting posting) {
        if (!existing.currency().equals(posting.currency())
                || existing.type() != posting.type()
                || !existing.bizNo().equals(posting.bizNo())
                || existing.amount().compareTo(posting.amount()) != 0
                || !Objects.equals(existing.referenceTransactionNo(), posting.referenceTransactionNo())) {
            throw new BusinessException(WalletErrorCode.IDEMPOTENCY_CONFLICT);
        }
        return toResult(existing, true);
    }

    private void validateReference(WalletAccount account, NormalizedPosting posting) {
        WalletTransactionType expectedSource;
        Set<WalletTransactionType> consumers;
        switch (posting.type()) {
            case DEBIT, UNFREEZE -> {
                expectedSource = WalletTransactionType.FREEZE;
                consumers = FREEZE_CONSUMERS;
            }
            case REFUND -> {
                expectedSource = WalletTransactionType.DEBIT;
                consumers = DEBIT_REVERSALS;
            }
            case RECHARGE, FREEZE -> {
                if (posting.referenceTransactionNo() != null) {
                    throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REFERENCE);
                }
                return;
            }
            case ADJUST -> throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
            default -> throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        if (posting.referenceTransactionNo() == null) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REFERENCE);
        }
        WalletTransaction source = walletTransactionRepository
                .findByTransactionNo(posting.referenceTransactionNo())
                .orElseThrow(() -> new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REFERENCE));
        if (source.type() != expectedSource
                || !source.userId().equals(account.userId())
                || !source.accountId().equals(account.id())
                || !source.currency().equals(account.currency())) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REFERENCE);
        }
        BigDecimal alreadyConsumed = walletTransactionRepository.sumAmountByReferenceAndTypes(
                source.transactionNo(), consumers);
        if (alreadyConsumed.add(posting.amount()).compareTo(source.amount()) > 0) {
            throw new BusinessException(WalletErrorCode.TRANSACTION_REFERENCE_EXCEEDED);
        }
    }

    private static NormalizedPosting normalize(WalletPostingCommand command) {
        if (command == null || command.userId() == null || command.userId() <= 0
                || command.type() == null || command.type() == WalletTransactionType.ADJUST) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        String currency = normalizeRequired(command.currency(), 3).toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        String bizNo = normalizeRequired(command.bizNo(), 64);
        String idempotencyKey = normalizeRequired(command.idempotencyKey(), 128);
        String reference = normalizeOptional(command.referenceTransactionNo(), 64);
        String remark = normalizeOptional(command.remark(), 512);
        BigDecimal amount;
        try {
            amount = command.amount() == null
                    ? null
                    : command.amount().setScale(4, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        if (amount == null || amount.signum() <= 0
                || amount.scale() > 4 || amount.precision() - amount.scale() > 15) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        return new NormalizedPosting(
                command.userId(), currency, command.type(), bizNo, amount,
                idempotencyKey, reference, remark);
    }

    private static String normalizeRequired(String value, int maxLength) {
        String normalized = normalizeOptional(value, maxLength);
        if (normalized == null) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        }
        return normalized;
    }

    private static BusinessException mapBalanceFailure(WalletBalanceException exception) {
        WalletErrorCode code = switch (exception.failure()) {
            case ACCOUNT_UNAVAILABLE -> WalletErrorCode.ACCOUNT_UNAVAILABLE;
            case INSUFFICIENT_AVAILABLE -> WalletErrorCode.INSUFFICIENT_AVAILABLE_BALANCE;
            case INSUFFICIENT_FROZEN -> WalletErrorCode.INSUFFICIENT_FROZEN_BALANCE;
            case BALANCE_LIMIT_EXCEEDED -> WalletErrorCode.BALANCE_LIMIT_EXCEEDED;
        };
        return new BusinessException(code);
    }

    private static WalletTransactionDirection directionFor(WalletTransactionType type) {
        return switch (type) {
            case RECHARGE, REFUND -> WalletTransactionDirection.IN;
            case FREEZE -> WalletTransactionDirection.FREEZE;
            case DEBIT -> WalletTransactionDirection.OUT;
            case UNFREEZE -> WalletTransactionDirection.UNFREEZE;
            case ADJUST -> throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_REQUEST);
        };
    }

    private static String nextTransactionNo() {
        return "WT" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    static WalletPostingResult toResult(WalletTransaction transaction, boolean replayed) {
        return new WalletPostingResult(
                transaction.id(),
                transaction.transactionNo(),
                transaction.accountId(),
                transaction.userId(),
                transaction.type(),
                transaction.bizNo(),
                transaction.direction(),
                transaction.amount(),
                transaction.currency(),
                transaction.availableBefore(),
                transaction.availableAfter(),
                transaction.frozenBefore(),
                transaction.frozenAfter(),
                transaction.idempotencyKey(),
                transaction.referenceTransactionNo(),
                transaction.remark(),
                transaction.createdAt(),
                replayed);
    }

    private record NormalizedPosting(
            Long userId,
            String currency,
            WalletTransactionType type,
            String bizNo,
            BigDecimal amount,
            String idempotencyKey,
            String referenceTransactionNo,
            String remark) {
    }
}
