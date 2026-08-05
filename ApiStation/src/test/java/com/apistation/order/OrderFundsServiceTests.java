package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFundOperation;
import com.apistation.order.api.OrderFundResult;
import com.apistation.order.internal.application.OrderFundsService;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionReference;
import com.apistation.wallet.api.WalletTransactionReferenceReader;
import com.apistation.wallet.api.WalletTransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderFundsServiceTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private WalletLedger walletLedger;
    @Mock private WalletTransactionReferenceReader referenceReader;

    private OrderFundsService service;

    @BeforeEach
    void setUp() {
        service = new OrderFundsService(orderRepository, walletLedger, referenceReader);
    }

    @Test
    void debitReferencesFreezeAndUsesDeterministicIdempotencyKey() {
        SmsOrder order = order("8.5000");
        when(orderRepository.findByOrderNo("SO-ONE")).thenReturn(Optional.of(order));
        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:FREEZE:SO-ONE"))
                .thenReturn(Optional.of(reference("WT-FREEZE", WalletTransactionType.FREEZE)));
        when(walletLedger.post(any())).thenReturn(posting(
                "WT-DEBIT", WalletTransactionType.DEBIT, "WT-FREEZE", false));

        OrderFundResult result = service.debit(" SO-ONE ");

        assertEquals(OrderFundOperation.DEBIT, result.operation());
        assertEquals("WT-DEBIT", result.transactionNo());
        assertEquals("WT-FREEZE", result.referenceTransactionNo());
        assertTrue(result.applied());
        assertFalse(result.replayed());
        ArgumentCaptor<WalletPostingCommand> command =
                ArgumentCaptor.forClass(WalletPostingCommand.class);
        verify(walletLedger).post(command.capture());
        assertEquals(WalletTransactionType.DEBIT, command.getValue().type());
        assertEquals("SO-ONE", command.getValue().bizNo());
        assertEquals("ORDER:DEBIT:SO-ONE", command.getValue().idempotencyKey());
        assertEquals("WT-FREEZE", command.getValue().referenceTransactionNo());
    }

    @Test
    void unfreezeAndRefundUseTheRequiredReferenceChain() {
        SmsOrder order = order("8.5000");
        when(orderRepository.findByOrderNo("SO-ONE")).thenReturn(Optional.of(order));
        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:FREEZE:SO-ONE"))
                .thenReturn(Optional.of(reference("WT-FREEZE", WalletTransactionType.FREEZE)));
        when(walletLedger.post(any())).thenReturn(posting(
                "WT-UNFREEZE", WalletTransactionType.UNFREEZE, "WT-FREEZE", true));

        OrderFundResult unfrozen = service.unfreeze("SO-ONE");

        assertEquals(OrderFundOperation.UNFREEZE, unfrozen.operation());
        assertTrue(unfrozen.replayed());

        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:DEBIT:SO-ONE"))
                .thenReturn(Optional.of(reference("WT-DEBIT", WalletTransactionType.DEBIT)));
        when(walletLedger.post(any())).thenReturn(posting(
                "WT-REFUND", WalletTransactionType.REFUND, "WT-DEBIT", false));

        OrderFundResult refunded = service.refund("SO-ONE");

        assertEquals(OrderFundOperation.REFUND, refunded.operation());
        assertEquals("WT-DEBIT", refunded.referenceTransactionNo());
    }

    @Test
    void missingReferencesAndLedgerConflictsUseStableOrderErrors() {
        SmsOrder order = order("8.5000");
        when(orderRepository.findByOrderNo("SO-ONE")).thenReturn(Optional.of(order));
        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:FREEZE:SO-ONE"))
                .thenReturn(Optional.empty());

        BusinessException missingFreeze = assertThrows(
                BusinessException.class,
                () -> service.debit("SO-ONE"));
        assertEquals(OrderErrorCode.FUNDS_NOT_RESERVED, missingFreeze.errorCode());

        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:DEBIT:SO-ONE"))
                .thenReturn(Optional.empty());
        BusinessException missingDebit = assertThrows(
                BusinessException.class,
                () -> service.refund("SO-ONE"));
        assertEquals(OrderErrorCode.FUNDS_NOT_DEBITED, missingDebit.errorCode());

        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:FREEZE:SO-ONE"))
                .thenReturn(Optional.of(reference("WT-FREEZE", WalletTransactionType.FREEZE)));
        when(walletLedger.post(any())).thenThrow(
                new BusinessException(WalletErrorCode.TRANSACTION_REFERENCE_EXCEEDED));
        BusinessException conflict = assertThrows(
                BusinessException.class,
                () -> service.unfreeze("SO-ONE"));
        assertEquals(OrderErrorCode.FUNDS_STATE_CONFLICT, conflict.errorCode());
    }

    @Test
    void mismatchedSourceBusinessDataIsRejectedBeforeLedgerPosting() {
        SmsOrder order = order("8.5000");
        when(orderRepository.findByOrderNo("SO-ONE")).thenReturn(Optional.of(order));
        WalletTransactionReference mismatched = new WalletTransactionReference(
                "WT-FREEZE",
                7L,
                21L,
                WalletTransactionType.FREEZE,
                "SO-OTHER",
                new BigDecimal("8.5000"),
                "CNY",
                "ORDER:FREEZE:SO-ONE",
                null);
        when(referenceReader.findByUserIdAndIdempotencyKey(7L, "ORDER:FREEZE:SO-ONE"))
                .thenReturn(Optional.of(mismatched));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.debit("SO-ONE"));

        assertEquals(OrderErrorCode.FUNDS_STATE_CONFLICT, exception.errorCode());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void zeroPriceOrderNeedsNoWalletTransaction() {
        when(orderRepository.findByOrderNo("SO-ONE"))
                .thenReturn(Optional.of(order("0.0000")));

        OrderFundResult result = service.debit("SO-ONE");

        assertFalse(result.applied());
        assertNull(result.transactionNo());
        assertEquals(new BigDecimal("0.0000"), result.amount());
        verify(referenceReader, never()).findByUserIdAndIdempotencyKey(any(), any());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void invalidAndUnknownOrderNumbersAreRejectedBeforeWalletAccess() {
        BusinessException invalid = assertThrows(
                BusinessException.class,
                () -> service.debit(" "));
        assertEquals(OrderErrorCode.INVALID_FUNDS_REQUEST, invalid.errorCode());

        when(orderRepository.findByOrderNo("SO-MISSING")).thenReturn(Optional.empty());
        BusinessException missing = assertThrows(
                BusinessException.class,
                () -> service.debit("SO-MISSING"));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, missing.errorCode());
        verify(walletLedger, never()).post(any());
    }

    private static SmsOrder order(String amount) {
        LocalDateTime now = LocalDateTime.now();
        return SmsOrder.create(
                "SO-ONE",
                7L,
                9L,
                "CN",
                "TELEGRAM",
                "Telegram",
                new BigDecimal(amount),
                "CNY",
                "order-idem",
                "127.0.0.1",
                now,
                now.plusMinutes(20));
    }

    private static WalletTransactionReference reference(
            String transactionNo,
            WalletTransactionType type) {
        return new WalletTransactionReference(
                transactionNo,
                7L,
                21L,
                type,
                "SO-ONE",
                new BigDecimal("8.5000"),
                "CNY",
                "reference-idem",
                null);
    }

    private static WalletPostingResult posting(
            String transactionNo,
            WalletTransactionType type,
            String referenceTransactionNo,
            boolean replayed) {
        WalletTransactionDirection direction = switch (type) {
            case DEBIT -> WalletTransactionDirection.OUT;
            case UNFREEZE -> WalletTransactionDirection.UNFREEZE;
            case REFUND -> WalletTransactionDirection.IN;
            default -> WalletTransactionDirection.FREEZE;
        };
        return new WalletPostingResult(
                41L,
                transactionNo,
                21L,
                7L,
                type,
                "SO-ONE",
                direction,
                new BigDecimal("8.5000"),
                "CNY",
                new BigDecimal("1.5000"),
                new BigDecimal("1.5000"),
                new BigDecimal("8.5000"),
                new BigDecimal("0.0000"),
                "operation-idem",
                referenceTransactionNo,
                "test",
                LocalDateTime.now(),
                replayed);
    }
}
