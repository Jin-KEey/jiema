package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.OrderOperatorType;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import com.apistation.product.api.SellableProductCatalog;
import com.apistation.product.api.SellableProductSnapshot;
import com.apistation.product.api.ProductSkuIdentityReader;
import com.apistation.wallet.api.WalletBalanceReader;
import com.apistation.wallet.api.WalletBalanceSnapshot;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCreationServiceTests {

    @Mock private SmsOrderRepository orderRepository;
    @Mock private SmsOrderStatusLogRepository statusLogRepository;
    @Mock private OrderUserLockRepository lockRepository;
    @Mock private ProductSkuIdentityReader productSkuIdentityReader;
    @Mock private SellableProductCatalog productCatalog;
    @Mock private WalletBalanceReader walletBalanceReader;
    @Mock private WalletLedger walletLedger;
    @Mock private OperationalMetrics operationalMetrics;

    private OrderCreationService service;

    @BeforeEach
    void setUp() {
        service = new OrderCreationService(
                orderRepository,
                statusLogRepository,
                lockRepository,
                productSkuIdentityReader,
                productCatalog,
                walletBalanceReader,
                walletLedger,
                operationalMetrics);
    }

    @Test
    void createsSnapshotOrderAndInitialStatusLogAfterAllChecks() {
        prepareNewOrder(product(2), activeWallet("20.0000"));
        when(orderRepository.save(any())).thenAnswer(invocation -> {
            SmsOrder order = invocation.getArgument(0);
            ReflectionTestUtils.setField(order, "id", 31L);
            return order;
        });
        when(statusLogRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        CreateOrderResult result = service.create(command(9L, "idem-1"));

        assertTrue(result.created());
        assertEquals(9L, result.order().productSkuId());
        assertEquals("CN", result.order().countryCode());
        assertEquals("TELEGRAM", result.order().serviceCode());
        assertEquals("Telegram", result.order().skuName());
        assertEquals(new BigDecimal("12.5000"), result.order().salePrice());
        assertEquals(OrderStatus.CREATED, result.order().status());
        assertTrue(result.order().expiresAt().isAfter(result.order().createdAt()));

        ArgumentCaptor<SmsOrderStatusLog> logCaptor = ArgumentCaptor.forClass(SmsOrderStatusLog.class);
        verify(statusLogRepository).save(logCaptor.capture());
        SmsOrderStatusLog statusLog = logCaptor.getValue();
        assertEquals(31L, statusLog.orderId());
        assertNull(statusLog.fromStatus());
        assertEquals(OrderStatus.CREATED, statusLog.toStatus());
        assertEquals("ORDER_CREATED", statusLog.reasonCode());
        assertEquals(OrderOperatorType.USER, statusLog.operatorType());
        assertEquals(7L, statusLog.operatorId());
        assertEquals("trace-1", statusLog.traceId());
        ArgumentCaptor<WalletPostingCommand> postingCaptor =
                ArgumentCaptor.forClass(WalletPostingCommand.class);
        verify(walletLedger).post(postingCaptor.capture());
        WalletPostingCommand posting = postingCaptor.getValue();
        assertEquals(WalletTransactionType.FREEZE, posting.type());
        assertEquals(result.order().orderNo(), posting.bizNo());
        assertEquals(new BigDecimal("12.5000"), posting.amount());
        assertEquals("ORDER:FREEZE:" + result.order().orderNo(), posting.idempotencyKey());
        assertNull(posting.referenceTransactionNo());
        verify(operationalMetrics).recordOrderCreation(
                eq("WEBSITE"), eq("CREATED"), eq("NONE"), any(Duration.class));
    }

    @Test
    void exactIdempotentReplayReturnsOriginalWithoutRecheckingMutableDependencies() {
        SmsOrder existing = existingOrder(9L, "idem-1");
        when(lockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existing));

        CreateOrderResult result = service.create(command(9L, "idem-1"));

        assertFalse(result.created());
        assertEquals("SO-EXISTING", result.order().orderNo());
        verify(productCatalog, never()).findSellableById(anyLong());
        verify(walletBalanceReader, never()).findByUserIdAndCurrency(any(), any());
        verify(statusLogRepository, never()).save(any());
        verify(walletLedger).post(any());
    }

    @Test
    void reusedIdempotencyKeyForDifferentSkuIsStableConflict() {
        when(lockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByUserIdAndIdempotencyKey(7L, "idem-1"))
                .thenReturn(Optional.of(existingOrder(10L, "idem-1")));

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.create(command(9L, "idem-1")));

        assertEquals(OrderErrorCode.IDEMPOTENCY_CONFLICT, exception.errorCode());
        verify(operationalMetrics).recordOrderCreation(
                eq("WEBSITE"), eq("FAILED"), eq("ORDER_IDEMPOTENCY_CONFLICT"),
                any(Duration.class));
        verify(orderRepository, never()).save(any());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void unavailableProductAndDailyLimitAreRejectedBeforeWalletRead() {
        prepareRequestWithoutProduct();
        BusinessException unavailable = assertThrows(
                BusinessException.class,
                () -> service.create(command(9L, "missing-product")));
        assertEquals(OrderErrorCode.PRODUCT_UNAVAILABLE, unavailable.errorCode());

        prepareRequest(product(2), "daily-limit");
        when(orderRepository.countCreatedBetween(any(), any(), any(), any())).thenReturn(2L);
        BusinessException limited = assertThrows(
                BusinessException.class,
                () -> service.create(command(9L, "daily-limit")));
        assertEquals(OrderErrorCode.DAILY_LIMIT_EXCEEDED, limited.errorCode());
        verify(walletBalanceReader, never()).findByUserIdAndCurrency(any(), any());
    }

    @Test
    void missingFrozenAndInsufficientWalletsReturnDistinctStableErrors() {
        prepareRequest(product(null), "missing-wallet");
        when(walletBalanceReader.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.empty());
        assertError(OrderErrorCode.WALLET_UNAVAILABLE, "missing-wallet");

        prepareRequest(product(null), "frozen-wallet");
        when(walletBalanceReader.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(wallet("20.0000", WalletStatus.FROZEN)));
        assertError(OrderErrorCode.WALLET_UNAVAILABLE, "frozen-wallet");

        prepareRequest(product(null), "poor-wallet");
        when(walletBalanceReader.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(activeWallet("12.4999")));
        assertError(OrderErrorCode.INSUFFICIENT_BALANCE, "poor-wallet");

        verify(orderRepository, never()).save(any());
        verify(walletLedger, never()).post(any());
    }

    @Test
    void malformedCommandIsRejectedBeforeUserLock() {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.create(new CreateOrderCommand(7L, 0L, " ", null, null)));

        assertEquals(OrderErrorCode.INVALID_CREATE_REQUEST, exception.errorCode());
        verify(lockRepository, never()).lockUser(any());
    }

    private void assertError(OrderErrorCode expected, String idempotencyKey) {
        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.create(command(9L, idempotencyKey)));
        assertEquals(expected, exception.errorCode());
    }

    private void prepareNewOrder(
            SellableProductSnapshot product,
            WalletBalanceSnapshot wallet) {
        prepareRequest(product, "idem-1");
        when(orderRepository.countCreatedBetween(any(), any(), any(), any())).thenReturn(0L);
        when(walletBalanceReader.findByUserIdAndCurrency(7L, "CNY"))
                .thenReturn(Optional.of(wallet));
    }

    private void prepareRequest(SellableProductSnapshot product, String idempotencyKey) {
        when(lockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByUserIdAndIdempotencyKey(7L, idempotencyKey))
                .thenReturn(Optional.empty());
        when(productCatalog.findSellableById(9L)).thenReturn(Optional.of(product));
    }

    private void prepareRequestWithoutProduct() {
        when(lockRepository.lockUser(7L)).thenReturn(true);
        when(orderRepository.findByUserIdAndIdempotencyKey(7L, "missing-product"))
                .thenReturn(Optional.empty());
        when(productCatalog.findSellableById(9L)).thenReturn(Optional.empty());
    }

    private static CreateOrderCommand command(Long skuId, String idempotencyKey) {
        return new CreateOrderCommand(7L, skuId, idempotencyKey, "127.0.0.1", "trace-1");
    }

    private static SellableProductSnapshot product(Integer dailyLimit) {
        return new SellableProductSnapshot(
                9L,
                "CN-TELEGRAM-ANY-CNY",
                "CN",
                "中国",
                "TELEGRAM",
                "Telegram",
                "ANY",
                new BigDecimal("12.5000"),
                "CNY",
                1200,
                dailyLimit);
    }

    private static WalletBalanceSnapshot activeWallet(String balance) {
        return wallet(balance, WalletStatus.ACTIVE);
    }

    private static WalletBalanceSnapshot wallet(String balance, WalletStatus status) {
        return new WalletBalanceSnapshot(
                21L,
                7L,
                "CNY",
                new BigDecimal(balance),
                new BigDecimal("0.0000"),
                status,
                0L);
    }

    private static SmsOrder existingOrder(Long skuId, String idempotencyKey) {
        LocalDateTime now = LocalDateTime.now();
        SmsOrder order = SmsOrder.create(
                "SO-EXISTING",
                7L,
                skuId,
                "CN",
                "TELEGRAM",
                "Telegram",
                new BigDecimal("12.5000"),
                "CNY",
                idempotencyKey,
                "127.0.0.1",
                now,
                now.plusMinutes(20));
        ReflectionTestUtils.setField(order, "id", 31L);
        return order;
    }
}
