package com.apistation.wallet;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.internal.application.ChangeWalletAccountStatusCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountCreationService;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletAccountManagementServiceTests {

    @Mock private WalletAccountRepository walletAccountRepository;
    @Mock private WalletAccountCreationService creationService;
    @Mock private OperationAuditWriter operationAuditWriter;
    @Mock private WalletAccount account;

    private WalletAccountManagementService service;

    @BeforeEach
    void setUp() {
        service = new WalletAccountManagementService(
                walletAccountRepository, creationService, operationAuditWriter);
    }

    @Test
    void existingAccountMakesOpenIdempotentWithoutAnotherWrite() {
        prepareAccountItem();
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(account));

        OpenWalletAccountResult result = service.open(openCommand());

        assertFalse(result.created());
        assertEquals(21L, result.account().id());
        verify(creationService, never()).create(any());
    }

    @Test
    void databaseUniqueRaceReturnsConcurrentWinnerIdempotently() {
        prepareAccountItem();
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.empty(), Optional.of(account));
        when(creationService.create(any()))
                .thenThrow(new DataIntegrityViolationException("uk_wallet_account_user_currency"));

        OpenWalletAccountResult result = service.open(openCommand());

        assertFalse(result.created());
        assertEquals(21L, result.account().id());
        verify(operationAuditWriter, never()).recordFailureSafely(any());
    }

    @Test
    void unresolvedDatabaseConflictMapsToStableErrorAndFailureAudit() {
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.empty());
        when(creationService.create(any()))
                .thenThrow(new DataIntegrityViolationException("foreign key conflict"));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.open(openCommand()));

        assertEquals(WalletErrorCode.ACCOUNT_STATE_CONFLICT, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> captor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(captor.capture());
        assertEquals("WALLET_ACCOUNT_CREATE", captor.getValue().operation());
        assertEquals(WalletErrorCode.ACCOUNT_STATE_CONFLICT.code(),
                captor.getValue().details().get("errorCode"));
    }

    @Test
    void databaseOptimisticConflictMapsToStableErrorAndFailureAudit() {
        prepareAccount();
        when(account.version()).thenReturn(2L);
        when(walletAccountRepository.findById(21L)).thenReturn(Optional.of(account));
        when(walletAccountRepository.save(account))
                .thenThrow(new ObjectOptimisticLockingFailureException(WalletAccount.class, 21L));
        ChangeWalletAccountStatusCommand command = statusCommand(2L, WalletStatus.FROZEN);

        BusinessException exception = assertThrows(
                BusinessException.class, () -> service.changeStatus(command));

        assertEquals(WalletErrorCode.ACCOUNT_STATE_CONFLICT, exception.errorCode());
        ArgumentCaptor<OperationAuditCommand> captor = ArgumentCaptor.forClass(OperationAuditCommand.class);
        verify(operationAuditWriter).recordFailureSafely(captor.capture());
        assertEquals("WALLET_ACCOUNT_STATUS_CHANGE", captor.getValue().operation());
        assertEquals(WalletErrorCode.ACCOUNT_STATE_CONFLICT.code(),
                captor.getValue().details().get("errorCode"));
        verify(operationAuditWriter, never()).recordSuccess(any());
    }

    @Test
    void missingAccountMapsToNotFoundBeforePersistence() {
        when(walletAccountRepository.findById(404L)).thenReturn(Optional.empty());
        ChangeWalletAccountStatusCommand command = new ChangeWalletAccountStatusCommand(
                404L, WalletStatus.FROZEN, 0, "目标不存在", 9L,
                "127.0.0.1", "wallet-missing");

        BusinessException exception = assertThrows(
                BusinessException.class, () -> service.changeStatus(command));

        assertEquals(WalletErrorCode.ACCOUNT_NOT_FOUND, exception.errorCode());
        verify(walletAccountRepository, never()).save(any());
        verify(operationAuditWriter).recordFailureSafely(any());
    }

    private OpenWalletAccountCommand openCommand() {
        return new OpenWalletAccountCommand(7L, "cny", "127.0.0.1", "wallet-open");
    }

    private ChangeWalletAccountStatusCommand statusCommand(long version, WalletStatus status) {
        return new ChangeWalletAccountStatusCommand(
                21L, status, version, "管理员冻结", 9L,
                "127.0.0.1", "wallet-status");
    }

    private void prepareAccount() {
        when(account.id()).thenReturn(21L);
        when(account.userId()).thenReturn(7L);
        when(account.currency()).thenReturn("CNY");
        when(account.status()).thenReturn(WalletStatus.ACTIVE);
    }

    private void prepareAccountItem() {
        prepareAccount();
        when(account.availableBalance()).thenReturn(new BigDecimal("0.0000"));
        when(account.frozenBalance()).thenReturn(new BigDecimal("0.0000"));
    }
}
