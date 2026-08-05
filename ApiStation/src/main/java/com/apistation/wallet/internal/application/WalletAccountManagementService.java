package com.apistation.wallet.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Service
public class WalletAccountManagementService {

    public static final String WALLET_ACCOUNT_STATUS_CHANGE = "WALLET_ACCOUNT_STATUS_CHANGE";

    private static final Logger log = LoggerFactory.getLogger(WalletAccountManagementService.class);

    private final WalletAccountRepository walletAccountRepository;
    private final WalletAccountCreationService creationService;
    private final OperationAuditWriter operationAuditWriter;

    public WalletAccountManagementService(
            WalletAccountRepository walletAccountRepository,
            WalletAccountCreationService creationService,
            OperationAuditWriter operationAuditWriter) {
        this.walletAccountRepository = walletAccountRepository;
        this.creationService = creationService;
        this.operationAuditWriter = operationAuditWriter;
    }

    public OpenWalletAccountResult open(OpenWalletAccountCommand command) {
        String currency = normalizeCurrency(command.currency());
        WalletAccount existing = walletAccountRepository
                .findByUserIdAndCurrency(command.userId(), currency)
                .orElse(null);
        if (existing != null) {
            return new OpenWalletAccountResult(WalletAccountItem.from(existing), false);
        }
        OpenWalletAccountCommand normalized = new OpenWalletAccountCommand(
                command.userId(), currency, command.clientIp(), command.traceId());
        try {
            WalletAccountItem created = creationService.create(normalized);
            log.info("wallet_account_created user_id={} account_id={} currency={}",
                    command.userId(), created.id(), currency);
            return new OpenWalletAccountResult(created, true);
        } catch (DataIntegrityViolationException exception) {
            WalletAccount concurrentWinner = walletAccountRepository
                    .findByUserIdAndCurrency(command.userId(), currency)
                    .orElse(null);
            if (concurrentWinner != null) {
                return new OpenWalletAccountResult(WalletAccountItem.from(concurrentWinner), false);
            }
            auditFailure(
                    WalletAccountCreationService.WALLET_ACCOUNT_CREATE,
                    command.userId() + ":" + currency,
                    command.userId(),
                    "USER",
                    command.clientIp(),
                    command.traceId(),
                    Map.of("userId", command.userId().toString(), "currency", currency),
                    WalletErrorCode.ACCOUNT_STATE_CONFLICT);
            throw new BusinessException(WalletErrorCode.ACCOUNT_STATE_CONFLICT);
        }
    }

    @Transactional
    public WalletAccountItem changeStatus(ChangeWalletAccountStatusCommand command) {
        WalletAccount account = walletAccountRepository.findById(command.accountId()).orElse(null);
        if (account == null) {
            auditFailure(
                    WALLET_ACCOUNT_STATUS_CHANGE,
                    command.accountId().toString(),
                    command.operatorId(),
                    "ADMIN",
                    command.clientIp(),
                    command.traceId(),
                    Map.of(),
                    WalletErrorCode.ACCOUNT_NOT_FOUND);
            throw new BusinessException(WalletErrorCode.ACCOUNT_NOT_FOUND);
        }
        if (account.version() != command.version()) {
            throw optimisticConflict(account, command);
        }
        WalletStatus previousStatus = account.status();
        if (previousStatus == command.targetStatus()) {
            Map<String, String> details = new LinkedHashMap<>();
            details.put("userId", account.userId().toString());
            details.put("currency", account.currency());
            details.put("previousStatus", previousStatus.name());
            details.put("requestedStatus", command.targetStatus().name());
            details.put("reason", command.reason());
            auditFailure(
                    WALLET_ACCOUNT_STATUS_CHANGE,
                    account.id().toString(),
                    command.operatorId(),
                    "ADMIN",
                    command.clientIp(),
                    command.traceId(),
                    details,
                    WalletErrorCode.INVALID_ACCOUNT_STATUS_TRANSITION);
            throw new BusinessException(WalletErrorCode.INVALID_ACCOUNT_STATUS_TRANSITION);
        }
        account.changeStatus(command.targetStatus());
        try {
            walletAccountRepository.save(account);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw optimisticConflict(account, command);
        }
        operationAuditWriter.recordSuccess(auditCommand(
                WALLET_ACCOUNT_STATUS_CHANGE,
                account.id().toString(),
                command.operatorId(),
                "ADMIN",
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "userId", account.userId().toString(),
                        "currency", account.currency(),
                        "previousStatus", previousStatus.name(),
                        "currentStatus", account.status().name(),
                        "reason", command.reason())));
        log.info("wallet_account_status_changed operator_id={} account_id={} from_status={} to_status={}",
                command.operatorId(), account.id(), previousStatus, account.status());
        return WalletAccountItem.from(account);
    }

    private BusinessException optimisticConflict(
            WalletAccount account,
            ChangeWalletAccountStatusCommand command) {
        auditFailure(
                WALLET_ACCOUNT_STATUS_CHANGE,
                account.id().toString(),
                command.operatorId(),
                "ADMIN",
                command.clientIp(),
                command.traceId(),
                Map.of(
                        "userId", account.userId().toString(),
                        "currency", account.currency()),
                WalletErrorCode.ACCOUNT_STATE_CONFLICT);
        return new BusinessException(WalletErrorCode.ACCOUNT_STATE_CONFLICT);
    }

    private void auditFailure(
            String operation,
            String targetId,
            Long operatorId,
            String operatorType,
            String clientIp,
            String traceId,
            Map<String, String> details,
            WalletErrorCode errorCode) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", errorCode.code());
        operationAuditWriter.recordFailureSafely(auditCommand(
                operation, targetId, operatorId, operatorType, clientIp, traceId, controlled));
    }

    private OperationAuditCommand auditCommand(
            String operation,
            String targetId,
            Long operatorId,
            String operatorType,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        return new OperationAuditCommand(
                operatorId,
                operatorType,
                "WALLET",
                operation,
                "WALLET_ACCOUNT",
                targetId,
                details,
                clientIp,
                traceId);
    }

    private static String normalizeCurrency(String value) {
        return value.strip().toUpperCase(Locale.ROOT);
    }
}
