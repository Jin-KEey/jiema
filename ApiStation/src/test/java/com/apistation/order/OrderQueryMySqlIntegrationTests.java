package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderPage;
import com.apistation.order.internal.application.OrderQuery;
import com.apistation.order.internal.application.OrderQueryService;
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
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_QUERY_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderQueryMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final OrderQueryService orderQueryService;
    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;

    @Autowired
    OrderQueryMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            OrderQueryService orderQueryService,
            JdbcTemplate jdbcTemplate,
            EntityManager entityManager) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.orderQueryService = orderQueryService;
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
    }

    @Test
    @Transactional
    void realMySqlEnforcesOwnershipCombinedFiltersLiteralKeywordStablePagingAndReadOnlyQueries() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        Long firstUserId = register("order_query_one_" + suffix.substring(0, 12));
        Long secondUserId = register("order_query_two_" + suffix.substring(0, 12));
        SkuItem sku = createSku(firstUserId, suffix);
        recharge(firstUserId, suffix + "1");
        recharge(secondUserId, suffix + "2");

        CreateOrderResult first = createOrder(firstUserId, sku.id(), "A" + suffix);
        CreateOrderResult second = createOrder(secondUserId, sku.id(), "B" + suffix);
        CreateOrderResult third = createOrder(secondUserId, sku.id(), "C" + suffix);
        LocalDateTime sameTime = LocalDateTime.of(2026, 8, 1, 10, 0);
        jdbcTemplate.update(
                "update sms_order set created_at = ?, updated_at = ?, status = 'COMPLETED', "
                        + "sku_name_snapshot = 'Telegram Premium' where order_no = ?",
                sameTime, sameTime, second.order().orderNo());
        jdbcTemplate.update(
                "update sms_order set created_at = ?, updated_at = ?, status = 'COMPLETED', "
                        + "sku_name_snapshot = 'Telegram Promo%_Literal' where order_no = ?",
                sameTime, sameTime, third.order().orderNo());
        jdbcTemplate.update(
                "update sms_order set created_at = ?, updated_at = ? where order_no = ?",
                sameTime.minusDays(1), sameTime.minusDays(1), first.order().orderNo());
        entityManager.clear();

        int ordersBefore = count("sms_order");
        int historyBefore = count("sms_order_status_log");
        int transactionsBefore = count("wallet_transaction");

        BusinessException foreign = assertThrows(
                BusinessException.class,
                () -> orderQueryService.getMine(firstUserId, second.order().orderNo()));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, foreign.errorCode());
        assertEquals(second.order().orderNo(), orderQueryService.getMine(
                secondUserId, second.order().orderNo().toLowerCase(Locale.ROOT)).orderNo());

        OrderPage page = orderQueryService.searchMine(secondUserId, new OrderQuery(
                firstUserId,
                sku.id(),
                OrderStatus.COMPLETED,
                null,
                "telegram",
                sameTime.toLocalDate().atStartOfDay(),
                sameTime.toLocalDate().plusDays(1).atStartOfDay(),
                0,
                1));
        assertEquals(2, page.totalElements());
        assertEquals(2, page.totalPages());
        assertEquals(third.order().orderNo(), page.items().getFirst().orderNo());

        OrderPage secondPage = orderQueryService.search(new OrderQuery(
                secondUserId, sku.id(), OrderStatus.COMPLETED, null, "telegram",
                null, null, 1, 1));
        assertEquals(second.order().orderNo(), secondPage.items().getFirst().orderNo());
        OrderPage exact = orderQueryService.search(new OrderQuery(
                null, null, null, second.order().orderNo().toLowerCase(Locale.ROOT), null,
                null, null, 0, 20));
        assertEquals(1, exact.totalElements());
        assertEquals(second.order().orderNo(), exact.items().getFirst().orderNo());
        OrderPage literal = orderQueryService.search(new OrderQuery(
                null, null, null, null, "%_", null, null, 0, 20));
        assertEquals(1, literal.totalElements());
        assertEquals(third.order().orderNo(), literal.items().getFirst().orderNo());

        assertEquals(ordersBefore, count("sms_order"));
        assertEquals(historyBefore, count("sms_order_status_log"));
        assertEquals(transactionsBefore, count("wallet_transaction"));
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL 订单查询测试")).id();
    }

    private SkuItem createSku(Long operatorId, String suffix) {
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "Q" + suffix.substring(0, 7),
                "+997",
                "查询测试地区",
                "Query Test Region",
                null,
                0,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-query-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "QRY_" + suffix.substring(0, 12),
                "查询测试服务",
                "Query Test",
                "真实 MySQL 订单查询测试",
                null,
                0,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-query-service"));
        return skuManagementService.create(new CreateSkuCommand(
                "QUERY_SKU_" + suffix.substring(0, 20),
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
                "mysql-order-query-sku"));
    }

    private void recharge(Long userId, String suffix) {
        walletAccountManagementService.open(new OpenWalletAccountCommand(
                userId, "CNY", "127.0.0.1", "mysql-order-query-wallet"));
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.RECHARGE,
                "ORDER-QUERY-" + suffix.substring(0, 16),
                new BigDecimal("30.0000"),
                "mysql-order-query-fund-" + suffix,
                null,
                "订单查询测试入账"));
    }

    private CreateOrderResult createOrder(Long userId, Long skuId, String key) {
        return orderCreationService.create(new CreateOrderCommand(
                userId,
                skuId,
                "mysql-order-query-create-" + key,
                "127.0.0.1",
                "mysql-order-query-create"));
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }
}
