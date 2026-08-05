package com.apistation.wallet;

import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;
import com.apistation.wallet.internal.domain.WalletRechargeOrder;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WalletRechargeOrderTests {

    @Test
    void testRechargeStartsPendingWithExactAmountAndCanBecomePaidOnce() {
        WalletRechargeOrder order = order("10.125");

        assertEquals(new BigDecimal("10.1250"), order.amount());
        assertEquals(WalletRechargeChannel.TEST, order.channel());
        assertEquals(WalletRechargeStatus.PENDING, order.status());
        assertNull(order.paidAt());

        order.markPaid(LocalDateTime.now());

        assertEquals(WalletRechargeStatus.PAID, order.status());
        assertNotNull(order.paidAt());
        assertThrows(IllegalStateException.class, order::close);
        assertThrows(IllegalStateException.class, order::fail);
    }

    @Test
    void pendingRechargeCanCloseOrFailButTerminalStatesCannotTransitionAgain() {
        WalletRechargeOrder closed = order("1.0000");
        closed.close();
        assertEquals(WalletRechargeStatus.CLOSED, closed.status());
        assertThrows(IllegalStateException.class, () -> closed.markPaid(LocalDateTime.now()));

        WalletRechargeOrder failed = order("2.0000");
        failed.fail();
        assertEquals(WalletRechargeStatus.FAILED, failed.status());
        assertThrows(IllegalStateException.class, failed::close);
    }

    @Test
    void rechargeRejectsNonPositiveTooPreciseAndTooLargeAmounts() {
        assertThrows(IllegalArgumentException.class, () -> order("0.0000"));
        assertThrows(IllegalArgumentException.class, () -> order("0.00001"));
        assertThrows(IllegalArgumentException.class, () -> order("1000000000000000.0000"));
    }

    private static WalletRechargeOrder order(String amount) {
        return WalletRechargeOrder.createTest(
                "WR-UNIT-1",
                7L,
                21L,
                new BigDecimal(amount),
                "CNY",
                "recharge-unit-idem");
    }
}
