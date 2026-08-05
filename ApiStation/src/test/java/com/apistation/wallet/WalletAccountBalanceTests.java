package com.apistation.wallet;

import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletBalanceException;
import com.apistation.wallet.internal.domain.WalletBalanceFailure;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WalletAccountBalanceTests {

    @Test
    void controlledOperationsKeepExactAvailableAndFrozenBalances() {
        WalletAccount account = WalletAccount.create(7L, "CNY");

        account.apply(WalletTransactionType.RECHARGE, new BigDecimal("20.1234"));
        account.apply(WalletTransactionType.FREEZE, new BigDecimal("10.1000"));
        account.apply(WalletTransactionType.DEBIT, new BigDecimal("6.0000"));
        account.apply(WalletTransactionType.UNFREEZE, new BigDecimal("4.1000"));
        account.apply(WalletTransactionType.REFUND, new BigDecimal("2.0000"));

        assertEquals(new BigDecimal("16.1234"), account.availableBalance());
        assertEquals(new BigDecimal("0.0000"), account.frozenBalance());
    }

    @Test
    void freezeRejectsInsufficientAvailableBalanceWithoutMutation() {
        WalletAccount account = WalletAccount.create(7L, "CNY");
        account.apply(WalletTransactionType.RECHARGE, new BigDecimal("1.0000"));

        WalletBalanceException exception = assertThrows(
                WalletBalanceException.class,
                () -> account.apply(WalletTransactionType.FREEZE, new BigDecimal("1.0001")));

        assertEquals(WalletBalanceFailure.INSUFFICIENT_AVAILABLE, exception.failure());
        assertEquals(new BigDecimal("1.0000"), account.availableBalance());
        assertEquals(new BigDecimal("0.0000"), account.frozenBalance());
    }

    @Test
    void debitRejectsInsufficientFrozenBalanceWithoutMutation() {
        WalletAccount account = WalletAccount.create(7L, "CNY");

        WalletBalanceException exception = assertThrows(
                WalletBalanceException.class,
                () -> account.apply(WalletTransactionType.DEBIT, new BigDecimal("0.0001")));

        assertEquals(WalletBalanceFailure.INSUFFICIENT_FROZEN, exception.failure());
        assertEquals(new BigDecimal("0.0000"), account.frozenBalance());
    }

    @Test
    void frozenAccountRejectsAllStandardPostings() {
        WalletAccount account = WalletAccount.create(7L, "CNY");
        account.changeStatus(WalletStatus.FROZEN);

        WalletBalanceException exception = assertThrows(
                WalletBalanceException.class,
                () -> account.apply(WalletTransactionType.RECHARGE, new BigDecimal("1.0000")));

        assertEquals(WalletBalanceFailure.ACCOUNT_UNAVAILABLE, exception.failure());
    }

    @Test
    void unsupportedScaleAndAdjustmentAreRejected() {
        WalletAccount account = WalletAccount.create(7L, "CNY");

        assertThrows(IllegalArgumentException.class,
                () -> account.apply(WalletTransactionType.RECHARGE, new BigDecimal("0.00001")));
        assertThrows(IllegalArgumentException.class,
                () -> account.apply(WalletTransactionType.ADJUST, new BigDecimal("1.0000")));
    }
}
