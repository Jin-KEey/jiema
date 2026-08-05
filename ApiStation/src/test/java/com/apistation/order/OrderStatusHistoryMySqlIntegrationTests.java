package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.AdminOrderStatusHistoryPage;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderStatusHistoryQueryService;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.application.CountryItem;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.CreateSkuCommand;
import com.apistation.product.internal.application.ServiceItem;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.SkuItem;
import com.apistation.product.internal.application.SkuManagementService;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_HISTORY_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderStatusHistoryMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final OrderCancellationService orderCancellationService;
    private final OrderStatusHistoryQueryService historyQueryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderStatusHistoryMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            OrderCancellationService orderCancellationService,
            OrderStatusHistoryQueryService historyQueryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.orderCancellationService = orderCancellationService;
        this.historyQueryService = historyQueryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlReadsOwnedAndAdminHistoryInStableOrderWithoutWritesThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        Long ownerId = register("order_history_" + suffix.substring(0, 12));
        Long otherId = register("order_history_other_" + suffix.substring(0, 8));
        SkuItem sku = createSku(ownerId, suffix);
        recharge(ownerId, suffix);
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                ownerId,
                sku.id(),
                "mysql-order-history-create-" + suffix,
                "127.0.0.1",
                "mysql-order-history-created"));
        orderCancellationService.cancel(new CancelOrderCommand(
                ownerId,
                created.order().orderNo(),
                0L,
                "  history cancellation  ",
                "mysql-order-history-cancelled"));
        int ordersBefore = count("sms_order");
        int historyBefore = count("sms_order_status_log");
        int transactionsBefore = count("wallet_transaction");

        BusinessException foreign = assertThrows(
                BusinessException.class,
                () -> historyQueryService.getMine(otherId, created.order().orderNo(), 0, 20));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, foreign.errorCode());

        OrderStatusHistoryPage first = historyQueryService.getMine(
                ownerId, created.order().orderNo().toLowerCase(Locale.ROOT), 0, 1);
        OrderStatusHistoryPage second = historyQueryService.getMine(
                ownerId, created.order().orderNo(), 1, 1);
        assertEquals(2, first.totalElements());
        assertEquals(2, first.totalPages());
        assertEquals(OrderStatus.CREATED, first.items().getFirst().toStatus());
        assertEquals("ORDER_CREATED", first.items().getFirst().reasonCode());
        assertEquals("用户创建订单", first.items().getFirst().reasonMessage());
        assertEquals(OrderStatus.CREATED, second.items().getFirst().fromStatus());
        assertEquals(OrderStatus.CANCELLED, second.items().getFirst().toStatus());
        assertEquals("USER_CANCELLED", second.items().getFirst().reasonCode());
        assertEquals("history cancellation", second.items().getFirst().reasonMessage());
        assertFalse(second.items().getFirst().createdAt().isBefore(first.items().getFirst().createdAt()));

        AdminOrderStatusHistoryPage admin = historyQueryService.get(
                created.order().orderNo(), 0, 20);
        assertEquals(2, admin.totalElements());
        assertEquals(ownerId, admin.items().getFirst().operatorId());
        assertEquals("mysql-order-history-created", admin.items().getFirst().traceId());
        assertEquals(ownerId, admin.items().get(1).operatorId());
        assertEquals("mysql-order-history-cancelled", admin.items().get(1).traceId());
        assertEquals("history cancellation", admin.items().get(1).reasonMessage());

        assertEquals(ordersBefore, count("sms_order"));
        assertEquals(historyBefore, count("sms_order_status_log"));
        assertEquals(transactionsBefore, count("wallet_transaction"));
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL order history test")).id();
    }

    private SkuItem createSku(Long operatorId, String suffix) {
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "H" + suffix.substring(0, 7),
                "+995",
                "History test region",
                "History Test Region",
                null,
                0,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-history-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "HIS_" + suffix.substring(0, 12),
                "History test service",
                "History Test",
                "Real MySQL order history test",
                null,
                0,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-history-service"));
        return skuManagementService.create(new CreateSkuCommand(
                "HISTORY_SKU_" + suffix.substring(0, 20),
                country.id(),
                service.id(),
                "ANY",
                new BigDecimal("6.7890"),
                "CNY",
                1200,
                10,
                0,
                SkuStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-history-sku"));
    }

    private void recharge(Long userId, String suffix) {
        walletAccountManagementService.open(new OpenWalletAccountCommand(
                userId, "CNY", "127.0.0.1", "mysql-order-history-wallet"));
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.RECHARGE,
                "ORDER-HISTORY-" + suffix.substring(0, 16),
                new BigDecimal("10.0000"),
                "mysql-order-history-fund-" + suffix,
                null,
                "Order history test recharge"));
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }
}
