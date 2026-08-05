package com.apistation.wallet.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class WalletAccountCreationService {

    public static final String WALLET_ACCOUNT_CREATE = "WALLET_ACCOUNT_CREATE";

    private final WalletAccountRepository walletAccountRepository;
    private final OperationAuditWriter operationAuditWriter;

    public WalletAccountCreationService(
            WalletAccountRepository walletAccountRepository,
            OperationAuditWriter operationAuditWriter) {
        this.walletAccountRepository = walletAccountRepository;
        this.operationAuditWriter = operationAuditWriter;
    }

    @Transactional
    public WalletAccountItem create(OpenWalletAccountCommand command) {
        WalletAccount account = WalletAccount.create(command.userId(), command.currency());
        walletAccountRepository.save(account);
        operationAuditWriter.recordSuccess(new OperationAuditCommand(
                command.userId(),
                "USER",
                "WALLET",
                WALLET_ACCOUNT_CREATE,
                "WALLET_ACCOUNT",
                account.id().toString(),
                Map.of(
                        "userId", command.userId().toString(),
                        "currency", account.currency(),
                        "currentStatus", account.status().name()),
                command.clientIp(),
                command.traceId()));
        return WalletAccountItem.from(account);
    }
}
