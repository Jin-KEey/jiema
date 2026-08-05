package com.apistation.integration;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.AdminOrderStatusHistoryPage;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CancelOrderResult;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderPage;
import com.apistation.order.internal.application.OrderQuery;
import com.apistation.order.internal.application.OrderQueryService;
import com.apistation.order.internal.application.OrderStatusHistoryPage;
import com.apistation.order.internal.application.OrderStatusHistoryQueryService;
import com.apistation.order.internal.application.OrderView;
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
import com.apistation.wallet.internal.application.CreateWalletRechargeCommand;
import com.apistation.wallet.internal.application.CreateWalletRechargeResult;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.application.WalletRechargeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_PRODUCT_WALLET_ORDER_INTEGRATION_TEST",
        matches = "(?i)true")
class ProductWalletOrderMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletRechargeService walletRechargeService;
    private final OrderCreationService orderCreationService;
    private final OrderCancellationService orderCancellationService;
    private final OrderQueryService orderQueryService;
    private final OrderStatusHistoryQueryService orderStatusHistoryQueryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    ProductWalletOrderMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletRechargeService walletRechargeService,
            OrderCreationService orderCreationService,
            OrderCancellationService orderCancellationService,
            OrderQueryService orderQueryService,
            OrderStatusHistoryQueryService orderStatusHistoryQueryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletRechargeService = walletRechargeService;
        this.orderCreationService = orderCreationService;
        this.orderCancellationService = orderCancellationService;
        this.orderQueryService = orderQueryService;
        this.orderStatusHistoryQueryService = orderStatusHistoryQueryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlRunsTheProductWalletOrderLifecycleIdempotentlyAndRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase();
        Long ownerId = register("p2_flow_" + suffix.substring(0, 12));
        Long otherId = register("p2_flow_other_" + suffix.substring(0, 8));
        SkuItem sku = createSku(ownerId, suffix);

        OpenWalletAccountResult opened = walletAccountManagementService.open(
                new OpenWalletAccountCommand(
                        ownerId, "CNY", "127.0.0.1", "mysql-p2-flow-wallet"));
        Long accountId = opened.account().id();
        CreateWalletRechargeCommand rechargeCommand = new CreateWalletRechargeCommand(
                ownerId,
                "cny",
                new BigDecimal("12.0000"),
                "mysql-p2-flow-recharge-" + suffix);
        CreateWalletRechargeResult recharge = walletRechargeService.createTest(rechargeCommand);
        CreateWalletRechargeResult rechargeReplay = walletRechargeService.createTest(rechargeCommand);
        assertTrue(recharge.created());
        assertFalse(rechargeReplay.created());
        assertEquals(recharge.recharge().rechargeNo(), rechargeReplay.recharge().rechargeNo());

        CreateOrderCommand createCommand = new CreateOrderCommand(
                ownerId,
                sku.id(),
                "mysql-p2-flow-order-" + suffix,
                "127.0.0.1",
                "mysql-p2-flow-created");
        CreateOrderResult order = orderCreationService.create(createCommand);
        CreateOrderResult orderReplay = orderCreationService.create(createCommand);
        assertTrue(order.created());
        assertFalse(orderReplay.created());
        assertEquals(order.order().orderNo(), orderReplay.order().orderNo());
        String orderNo = order.order().orderNo();

        BusinessException foreignOrder = assertThrows(
                BusinessException.class,
                () -> orderQueryService.getMine(otherId, orderNo));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, foreignOrder.errorCode());
        BusinessException foreignHistory = assertThrows(
                BusinessException.class,
                () -> orderStatusHistoryQueryService.getMine(otherId, orderNo, 0, 10));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, foreignHistory.errorCode());

        DbSnapshot beforeReads = snapshot(accountId, ownerId, orderNo);
        OrderView ownerView = orderQueryService.getMine(ownerId, orderNo);
        OrderView adminView = orderQueryService.get(orderNo);
        OrderPage ownerPage = orderQueryService.searchMine(ownerId, new OrderQuery(
                null, null, null, null, null, null, null, 0, 10));
        OrderStatusHistoryPage ownerHistory = orderStatusHistoryQueryService.getMine(
                ownerId, orderNo, 0, 10);
        AdminOrderStatusHistoryPage adminHistory = orderStatusHistoryQueryService.get(
                orderNo, 0, 10);
        assertEquals(OrderStatus.CREATED, ownerView.status());
        assertEquals(ownerView.orderNo(), adminView.orderNo());
        assertEquals(1, ownerPage.totalElements());
        assertEquals(1, ownerHistory.totalElements());
        assertEquals("用户创建订单", ownerHistory.items().getFirst().reasonMessage());
        assertEquals(ownerId, adminHistory.items().getFirst().operatorId());
        assertEquals("mysql-p2-flow-created", adminHistory.items().getFirst().traceId());
        assertEquals(beforeReads, snapshot(accountId, ownerId, orderNo));

        CancelOrderResult cancelled = orderCancellationService.cancel(new CancelOrderCommand(
                ownerId,
                orderNo,
                0L,
                "MySQL P2 flow cancellation",
                "mysql-p2-flow-cancelled"));
        CancelOrderResult cancelReplay = orderCancellationService.cancel(new CancelOrderCommand(
                ownerId,
                orderNo,
                0L,
                "must not overwrite",
                "mysql-p2-flow-cancel-replay"));
        assertTrue(cancelled.cancelledNow());
        assertFalse(cancelReplay.cancelledNow());
        assertEquals(OrderStatus.CANCELLED, cancelReplay.order().status());
        assertEquals(1L, cancelReplay.order().version());

        DbSnapshot beforeFinalReads = snapshot(accountId, ownerId, orderNo);
        OrderView finalOrder = orderQueryService.getMine(ownerId, orderNo);
        OrderStatusHistoryPage finalOwnerHistory = orderStatusHistoryQueryService.getMine(
                ownerId, orderNo, 0, 10);
        AdminOrderStatusHistoryPage finalAdminHistory = orderStatusHistoryQueryService.get(
                orderNo, 0, 10);
        assertEquals(OrderStatus.CANCELLED, finalOrder.status());
        assertEquals(2, finalOwnerHistory.totalElements());
        assertEquals("ORDER_CREATED", finalOwnerHistory.items().getFirst().reasonCode());
        assertEquals("USER_CANCELLED", finalOwnerHistory.items().get(1).reasonCode());
        assertEquals("MySQL P2 flow cancellation", finalOwnerHistory.items().get(1).reasonMessage());
        assertEquals(ownerId, finalAdminHistory.items().get(1).operatorId());
        assertEquals("mysql-p2-flow-cancelled", finalAdminHistory.items().get(1).traceId());
        assertEquals(beforeFinalReads, snapshot(accountId, ownerId, orderNo));

        assertEquals(new BigDecimal("12.0000"), decimalValue(
                "select available_balance from wallet_account where id = ?", accountId));
        assertEquals(new BigDecimal("0.0000"), decimalValue(
                "select frozen_balance from wallet_account where id = ?", accountId));
        assertEquals(3L, longValue(
                "select version from wallet_account where id = ?", accountId));
        assertEquals(1, count(
                "select count(*) from wallet_recharge_order where user_id = ?", ownerId));
        assertEquals(1, count(
                "select count(*) from sms_order where order_no = ?", orderNo));
        assertEquals(2, count(
                "select count(*) from sms_order_status_log where order_no = ?", orderNo));
        assertEquals(3, count(
                "select count(*) from wallet_transaction where user_id = ?", ownerId));
        assertEquals(1, count(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'FREEZE'",
                orderNo));
        assertEquals(1, count(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'UNFREEZE'",
                orderNo));
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL P2 integration test")).id();
    }

    private SkuItem createSku(Long operatorId, String suffix) {
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "I" + suffix.substring(0, 7),
                "+994",
                "P2集成测试地区",
                "P2 Integration Region",
                null,
                0,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-p2-flow-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "FLOW_" + suffix.substring(0, 12),
                "P2集成测试服务",
                "P2 Integration",
                "Real MySQL product wallet order integration test",
                null,
                0,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-p2-flow-service"));
        return skuManagementService.create(new CreateSkuCommand(
                "FLOW_SKU_" + suffix.substring(0, 20),
                country.id(),
                service.id(),
                "ANY",
                new BigDecimal("3.2500"),
                "CNY",
                1200,
                10,
                0,
                SkuStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-p2-flow-sku"));
    }

    private DbSnapshot snapshot(Long accountId, Long userId, String orderNo) {
        return new DbSnapshot(
                count("select count(*) from wallet_recharge_order where user_id = ?", userId),
                count("select count(*) from sms_order where order_no = ?", orderNo),
                count("select count(*) from sms_order_status_log where order_no = ?", orderNo),
                count("select count(*) from wallet_transaction where user_id = ?", userId),
                decimalValue("select available_balance from wallet_account where id = ?", accountId),
                decimalValue("select frozen_balance from wallet_account where id = ?", accountId),
                longValue("select version from wallet_account where id = ?", accountId));
    }

    private int count(String sql, Object argument) {
        Integer value = jdbcTemplate.queryForObject(sql, Integer.class, argument);
        assertNotNull(value);
        return value;
    }

    private BigDecimal decimalValue(String sql, Object argument) {
        BigDecimal value = jdbcTemplate.queryForObject(sql, BigDecimal.class, argument);
        assertNotNull(value);
        return value;
    }

    private long longValue(String sql, Object argument) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, argument);
        assertNotNull(value);
        return value;
    }

    private record DbSnapshot(
            int rechargeOrders,
            int orders,
            int histories,
            int transactions,
            BigDecimal available,
            BigDecimal frozen,
            long accountVersion) {
    }
}
