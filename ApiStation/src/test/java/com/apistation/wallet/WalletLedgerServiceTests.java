package com.apistation.wallet;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.WalletLedgerService;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletBalanceChange;
import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import com.apistation.wallet.internal.domain.WalletTransaction;
import com.apistation.wallet.internal.domain.WalletTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletLedgerServiceTests {

    @Mock private WalletAccountRepository walletAccountRepository;
    @Mock private WalletTransactionRepository walletTransactionRepository;
    @Mock private WalletPostingLockRepository postingLockRepository;

    private WalletLedgerService service;

    @BeforeEach
    void setUp() {
        service = new WalletLedgerService(
                walletAccountRepository,
                walletTransactionRepository,
                postingLockRepository);
    }

    @Test
    void rechargeNormalizesInputAndAppendsExactBalanceSnapshot() {
        WalletAccount account = account();
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(walletTransactionRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.empty());
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(account));

        WalletPostingResult result = service.post(command(
                WalletTransactionType.RECHARGE, "5.1234", "idem-1", null));

        assertFalse(result.replayed());
        assertEquals(WalletTransactionDirection.IN, result.direction());
        assertEquals(new BigDecimal("0.0000"), result.availableBefore());
        assertEquals(new BigDecimal("5.1234"), result.availableAfter());
        ArgumentCaptor<WalletTransaction> captor = ArgumentCaptor.forClass(WalletTransaction.class);
        verify(walletTransactionRepository).append(captor.capture());
        assertEquals("CNY", captor.getValue().currency());
        assertEquals(new BigDecimal("5.1234"), captor.getValue().amount());
    }

    @Test
    void exactRepeatedIdempotencyKeyReturnsOriginalWithoutAnotherMutation() {
        WalletAccount account = account();
        WalletTransaction existing = transaction(account, WalletTransactionType.RECHARGE,
                WalletTransactionDirection.IN, "5.0000", "idem-1", null);
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(walletTransactionRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existing));

        WalletPostingResult result = service.post(command(
                WalletTransactionType.RECHARGE, "5.0000", "idem-1", null));

        assertTrue(result.replayed());
        assertEquals(existing.transactionNo(), result.transactionNo());
        verify(walletAccountRepository, never()).findByUserIdAndCurrency(any(), any());
        verify(walletTransactionRepository, never()).append(any());
    }

    @Test
    void reusedIdempotencyKeyWithDifferentAmountIsStableConflict() {
        WalletAccount account = account();
        WalletTransaction existing = transaction(account, WalletTransactionType.RECHARGE,
                WalletTransactionDirection.IN, "5.0000", "idem-1", null);
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(walletTransactionRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existing));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.post(command(
                WalletTransactionType.RECHARGE, "6.0000", "idem-1", null)));

        assertEquals(WalletErrorCode.IDEMPOTENCY_CONFLICT, exception.errorCode());
        verify(walletTransactionRepository, never()).append(any());
    }

    @Test
    void debitRequiresFreezeReferenceFromSameAccount() {
        WalletAccount account = account();
        WalletTransaction wrongSource = transaction(account, WalletTransactionType.RECHARGE,
                WalletTransactionDirection.IN, "10.0000", "source-idem", null);
        prepareNewPosting(account, "debit-idem");
        when(walletTransactionRepository.findByTransactionNo("WT-SOURCE"))
                .thenReturn(Optional.of(wrongSource));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.post(command(
                WalletTransactionType.DEBIT, "1.0000", "debit-idem", "WT-SOURCE")));

        assertEquals(WalletErrorCode.INVALID_TRANSACTION_REFERENCE, exception.errorCode());
        verify(walletAccountRepository, never()).save(any());
    }

    @Test
    void freezeReferenceCannotBeConsumedBeyondOriginalAmount() {
        WalletAccount account = account();
        WalletTransaction source = transaction(account, WalletTransactionType.FREEZE,
                WalletTransactionDirection.FREEZE, "10.0000", "source-idem", null);
        prepareNewPosting(account, "debit-idem");
        when(walletTransactionRepository.findByTransactionNo("WT-SOURCE"))
                .thenReturn(Optional.of(source));
        when(walletTransactionRepository.sumAmountByReferenceAndTypes(
                "WT-SOURCE", Set.of(WalletTransactionType.DEBIT, WalletTransactionType.UNFREEZE)))
                .thenReturn(new BigDecimal("9.5000"));

        BusinessException exception = assertThrows(BusinessException.class, () -> service.post(command(
                WalletTransactionType.DEBIT, "0.5001", "debit-idem", "WT-SOURCE")));

        assertEquals(WalletErrorCode.TRANSACTION_REFERENCE_EXCEEDED, exception.errorCode());
        verify(walletAccountRepository, never()).save(any());
    }

    private void prepareNewPosting(WalletAccount account, String idempotencyKey) {
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(walletTransactionRepository.findByUserIdAndIdempotencyKey(7L, idempotencyKey))
                .thenReturn(Optional.empty());
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(account));
    }

    private static WalletPostingCommand command(
            WalletTransactionType type,
            String amount,
            String idempotencyKey,
            String reference) {
        return new WalletPostingCommand(
                7L,
                "cny",
                type,
                "biz-1",
                new BigDecimal(amount),
                idempotencyKey,
                reference,
                "unit test");
    }

    private static WalletAccount account() {
        WalletAccount account = WalletAccount.create(7L, "CNY");
        ReflectionTestUtils.setField(account, "id", 21L);
        return account;
    }

    private static WalletTransaction transaction(
            WalletAccount account,
            WalletTransactionType type,
            WalletTransactionDirection direction,
            String amount,
            String idempotencyKey,
            String reference) {
        BigDecimal exactAmount = new BigDecimal(amount);
        WalletBalanceChange change = new WalletBalanceChange(
                new BigDecimal("0.0000"),
                type == WalletTransactionType.RECHARGE ? exactAmount : new BigDecimal("0.0000"),
                new BigDecimal("0.0000"),
                type == WalletTransactionType.FREEZE ? exactAmount : new BigDecimal("0.0000"));
        WalletTransaction transaction = WalletTransaction.create(
                "WT-SOURCE",
                account,
                type,
                "biz-1",
                direction,
                exactAmount,
                change,
                idempotencyKey,
                reference,
                "unit test");
        ReflectionTestUtils.setField(transaction, "id", 31L);
        return transaction;
    }
}
