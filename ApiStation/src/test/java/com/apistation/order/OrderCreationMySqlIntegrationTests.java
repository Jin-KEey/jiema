package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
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
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_CREATE_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderCreationMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderCreationMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlPersistsExactIdempotentLimitedOrderAndHistoryThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase();
        Long userId = registrationService.register(new RegisterUserCommand(
                "order_it_" + suffix.substring(0, 16),
                "StrongPass123!",
                "MySQL 订单创建测试")).id();
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "X" + suffix.substring(0, 7),
                "+999",
                "订单测试地区",
                "Order Test Region",
                null,
                0,
                CountryStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-order-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "ORD_" + suffix.substring(0, 12),
                "订单测试服务",
                "Order Test",
                "真实 MySQL 订单创建测试",
                null,
                0,
                ServiceStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-order-service"));
        SkuItem sku = skuManagementService.create(new CreateSkuCommand(
                "ORDER_SKU_" + suffix.substring(0, 20),
                country.id(),
                service.id(),
                "ANY",
                new BigDecimal("6.7890"),
                "CNY",
                1200,
                1,
                0,
                SkuStatus.ACTIVE,
                userId,
                "127.0.0.1",
                "mysql-order-sku"));
        OpenWalletAccountResult opened = walletAccountManagementService.open(
                new OpenWalletAccountCommand(
                        userId, "CNY", "127.0.0.1", "mysql-order-wallet"));
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.RECHARGE,
                "ORDER-TEST-" + suffix.substring(0, 16),
                new BigDecimal("10.0000"),
                "mysql-order-fund-" + suffix,
                null,
                "订单测试入账"));

        CreateOrderCommand command = new CreateOrderCommand(
                userId,
                sku.id(),
                "mysql-order-create-" + suffix,
                "127.0.0.1",
                "mysql-order-create");
        CreateOrderResult created = orderCreationService.create(command);
        CreateOrderResult replayed = orderCreationService.create(command);

        assertTrue(created.created());
        assertFalse(replayed.created());
        assertEquals(created.order().orderNo(), replayed.order().orderNo());
        assertEquals(OrderStatus.CREATED, created.order().status());
        assertEquals(new BigDecimal("6.7890"), created.order().salePrice());
        assertEquals(new BigDecimal("6.7890"), jdbcTemplate.queryForObject(
                "select sale_price from sms_order where order_no = ?",
                BigDecimal.class,
                created.order().orderNo()));
        assertEquals("ORDER_CREATED", jdbcTemplate.queryForObject(
                "select reason_code from sms_order_status_log where order_no = ?",
                String.class,
                created.order().orderNo()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where order_id = ?",
                Integer.class,
                created.order().id()));
        assertEquals(new BigDecimal("3.2110"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                opened.account().id()));
        assertEquals(new BigDecimal("6.7890"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                opened.account().id()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_type = 'FREEZE' and biz_no = ?",
                Integer.class,
                created.order().orderNo()));

        BusinessException idempotencyConflict = assertThrows(
                BusinessException.class,
                () -> orderCreationService.create(new CreateOrderCommand(
                        userId,
                        sku.id() + 1,
                        command.idempotencyKey(),
                        "127.0.0.1",
                        "mysql-order-conflict")));
        assertEquals(OrderErrorCode.IDEMPOTENCY_CONFLICT, idempotencyConflict.errorCode());

        BusinessException dailyLimit = assertThrows(
                BusinessException.class,
                () -> orderCreationService.create(new CreateOrderCommand(
                        userId,
                        sku.id(),
                        "mysql-order-second-" + suffix,
                        "127.0.0.1",
                        "mysql-order-limit")));
        assertEquals(OrderErrorCode.DAILY_LIMIT_EXCEEDED, dailyLimit.errorCode());
    }
}
