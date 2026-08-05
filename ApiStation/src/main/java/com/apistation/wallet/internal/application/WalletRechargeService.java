package com.apistation.wallet.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import com.apistation.wallet.internal.domain.WalletRechargeOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

@Service
public class WalletRechargeService {

    private static final Logger log = LoggerFactory.getLogger(WalletRechargeService.class);

    private final WalletRechargeOrderRepository rechargeOrderRepository;
    private final WalletAccountRepository walletAccountRepository;
    private final WalletPostingLockRepository postingLockRepository;
    private final WalletLedger walletLedger;

    public WalletRechargeService(
            WalletRechargeOrderRepository rechargeOrderRepository,
            WalletAccountRepository walletAccountRepository,
            WalletPostingLockRepository postingLockRepository,
            WalletLedger walletLedger) {
        this.rechargeOrderRepository = rechargeOrderRepository;
        this.walletAccountRepository = walletAccountRepository;
        this.postingLockRepository = postingLockRepository;
        this.walletLedger = walletLedger;
    }

    @Transactional
    public CreateWalletRechargeResult createTest(CreateWalletRechargeCommand command) {
        NormalizedRecharge request = normalize(command);
        if (!postingLockRepository.lockUser(request.userId())) {
            throw new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND);
        }
        WalletRechargeOrder existing = rechargeOrderRepository
                .findByUserIdAndIdempotencyKey(request.userId(), request.idempotencyKey())
                .orElse(null);
        if (existing != null) {
            return replay(existing, request);
        }

        WalletAccount account = walletAccountRepository
                .findByUserIdAndCurrency(request.userId(), request.currency())
                .orElseThrow(() -> new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND));
        if (account.status() != WalletStatus.ACTIVE) {
            throw new BusinessException(WalletErrorCode.ACCOUNT_UNAVAILABLE);
        }

        WalletRechargeOrder order = WalletRechargeOrder.createTest(
                nextRechargeNo(),
                request.userId(),
                account.id(),
                request.amount(),
                request.currency(),
                request.idempotencyKey());
        try {
            rechargeOrderRepository.save(order);
            walletLedger.post(new WalletPostingCommand(
                    request.userId(),
                    request.currency(),
                    WalletTransactionType.RECHARGE,
                    order.rechargeNo(),
                    request.amount(),
                    "RECHARGE:" + order.rechargeNo(),
                    null,
                    "TEST 模拟充值"));
            order.markPaid(LocalDateTime.now());
            rechargeOrderRepository.save(order);
        } catch (DataIntegrityViolationException | ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(WalletErrorCode.RECHARGE_STATE_CONFLICT);
        }
        log.info(
                "wallet_recharge_paid recharge_no={} user_id={} account_id={} amount={} currency={} channel={}",
                order.rechargeNo(),
                order.userId(),
                order.accountId(),
                order.amount(),
                order.currency(),
                order.channel());
        return new CreateWalletRechargeResult(WalletRechargeItem.from(order), true);
    }

    private static CreateWalletRechargeResult replay(
            WalletRechargeOrder existing,
            NormalizedRecharge request) {
        if (!existing.matchesTestRequest(request.amount(), request.currency())) {
            throw new BusinessException(WalletErrorCode.RECHARGE_IDEMPOTENCY_CONFLICT);
        }
        return new CreateWalletRechargeResult(WalletRechargeItem.from(existing), false);
    }

    private static NormalizedRecharge normalize(CreateWalletRechargeCommand command) {
        if (command == null || command.userId() == null || command.userId() <= 0) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        String currency = normalizeRequired(command.currency(), 3).toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        String idempotencyKey = normalizeRequired(command.idempotencyKey(), 128);
        BigDecimal amount;
        try {
            amount = command.amount() == null
                    ? null
                    : command.amount().setScale(4, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        if (amount == null || amount.signum() <= 0
                || amount.precision() - amount.scale() > 15) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        return new NormalizedRecharge(
                command.userId(), currency, amount, idempotencyKey);
    }

    private static String normalizeRequired(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_REQUEST);
        }
        return normalized;
    }

    private static String nextRechargeNo() {
        return "WR" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    private record NormalizedRecharge(
            Long userId,
            String currency,
            BigDecimal amount,
            String idempotencyKey) {
    }
}
