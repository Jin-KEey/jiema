package com.apistation.wallet;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletRechargeStatus;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.CreateWalletRechargeCommand;
import com.apistation.wallet.internal.application.CreateWalletRechargeResult;
import com.apistation.wallet.internal.application.WalletRechargeService;
import com.apistation.wallet.internal.domain.WalletAccount;
import com.apistation.wallet.internal.domain.WalletAccountRepository;
import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import com.apistation.wallet.internal.domain.WalletRechargeOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WalletRechargeServiceTests {

    @Mock private WalletRechargeOrderRepository rechargeOrderRepository;
    @Mock private WalletAccountRepository walletAccountRepository;
    @Mock private WalletPostingLockRepository postingLockRepository;
    @Mock private WalletLedger walletLedger;

    private WalletRechargeService service;

    @BeforeEach
    void setUp() {
        service = new WalletRechargeService(
                rechargeOrderRepository,
                walletAccountRepository,
                postingLockRepository,
                walletLedger);
    }

    @Test
    void createsPendingOrderThenPostsRechargeAndReturnsPaidResult() {
        WalletAccount account = account();
        prepareNewRecharge(account, "idem-1");
        when(rechargeOrderRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        CreateWalletRechargeResult result = service.createTest(command("10.125", "idem-1"));

        assertTrue(result.created());
        assertEquals(new BigDecimal("10.1250"), result.recharge().amount());
        assertEquals(WalletRechargeStatus.PAID, result.recharge().status());
        assertNotNull(result.recharge().paidAt());
        ArgumentCaptor<WalletPostingCommand> posting = ArgumentCaptor.forClass(WalletPostingCommand.class);
        verify(walletLedger).post(posting.capture());
        assertEquals(WalletTransactionType.RECHARGE, posting.getValue().type());
        assertEquals(result.recharge().rechargeNo(), posting.getValue().bizNo());
        assertEquals("RECHARGE:" + result.recharge().rechargeNo(), posting.getValue().idempotencyKey());
        assertEquals(new BigDecimal("10.1250"), posting.getValue().amount());
        verify(rechargeOrderRepository, times(2)).save(any());
    }

    @Test
    void exactIdempotentReplayReturnsOriginalWithoutAnotherLedgerPosting() {
        WalletRechargeOrder existing = paidOrder("5.0000", "idem-1");
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(rechargeOrderRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existing));

        CreateWalletRechargeResult result = service.createTest(command("5", "idem-1"));

        assertFalse(result.created());
        assertEquals("WR-EXISTING", result.recharge().rechargeNo());
        assertEquals(WalletRechargeStatus.PAID, result.recharge().status());
        verify(walletLedger, never()).post(any());
        verify(walletAccountRepository, never()).findByUserIdAndCurrency(any(), any());
    }

    @Test
    void reusedIdempotencyKeyWithDifferentAmountIsStableConflict() {
        WalletRechargeOrder existing = paidOrder("5.0000", "idem-1");
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(rechargeOrderRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existing));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.createTest(command("5.0001", "idem-1")));

        assertEquals(WalletErrorCode.RECHARGE_IDEMPOTENCY_CONFLICT, exception.errorCode());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void frozenAccountAndInvalidPrecisionAreRejectedBeforePosting() {
        WalletAccount account = account();
        account.changeStatus(WalletStatus.FROZEN);
        prepareNewRecharge(account, "frozen-idem");

        BusinessException frozen = assertThrows(
                BusinessException.class,
                () -> service.createTest(command("1.0000", "frozen-idem")));
        BusinessException precision = assertThrows(
                BusinessException.class,
                () -> service.createTest(command("0.00001", "precision-idem")));

        assertEquals(WalletErrorCode.ACCOUNT_UNAVAILABLE, frozen.errorCode());
        assertEquals(WalletErrorCode.INVALID_RECHARGE_REQUEST, precision.errorCode());
        verify(walletLedger, never()).post(any());
    }

    private void prepareNewRecharge(WalletAccount account, String idempotencyKey) {
        when(postingLockRepository.lockUser(7L)).thenReturn(true);
        when(rechargeOrderRepository.findByUserIdAndIdempotencyKey(7L, idempotencyKey))
                .thenReturn(Optional.empty());
        when(walletAccountRepository.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(account));
    }

    private static CreateWalletRechargeCommand command(String amount, String idempotencyKey) {
        return new CreateWalletRechargeCommand(
                7L,
                "cny",
                new BigDecimal(amount),
                idempotencyKey);
    }

    private static WalletAccount account() {
        WalletAccount account = WalletAccount.create(7L, "CNY");
        ReflectionTestUtils.setField(account, "id", 21L);
        return account;
    }

    private static WalletRechargeOrder paidOrder(String amount, String idempotencyKey) {
        WalletRechargeOrder order = WalletRechargeOrder.createTest(
                "WR-EXISTING",
                7L,
                21L,
                new BigDecimal(amount),
                "CNY",
                idempotencyKey);
        order.markPaid(LocalDateTime.now());
        ReflectionTestUtils.setField(order, "id", 31L);
        return order;
    }
}
