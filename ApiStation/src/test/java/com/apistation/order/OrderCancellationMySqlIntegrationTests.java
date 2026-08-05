package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CancelOrderResult;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.OrderCreationService;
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
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_CANCEL_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderCancellationMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final OrderCancellationService orderCancellationService;
    private final OrderQueryService orderQueryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderCancellationMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            OrderCancellationService orderCancellationService,
            OrderQueryService orderQueryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.orderCancellationService = orderCancellationService;
        this.orderQueryService = orderQueryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void realMySqlCancelsOwnedOrderWithAtomicHistoryAndIdempotentUnfreezeThenRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        Long ownerId = register("order_cancel_" + suffix.substring(0, 12));
        Long otherId = register("order_cancel_other_" + suffix.substring(0, 8));
        SkuItem sku = createSku(ownerId, suffix);
        OpenWalletAccountResult wallet = recharge(ownerId, suffix);
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                ownerId,
                sku.id(),
                "mysql-order-cancel-create-" + suffix,
                "127.0.0.1",
                "mysql-order-cancel-create"));

        BusinessException foreign = assertThrows(
                BusinessException.class,
                () -> orderCancellationService.cancel(new CancelOrderCommand(
                        otherId,
                        created.order().orderNo(),
                        0L,
                        "not mine",
                        "mysql-order-cancel-foreign")));
        assertEquals(OrderErrorCode.ORDER_NOT_FOUND, foreign.errorCode());

        CancelOrderResult cancelled = orderCancellationService.cancel(new CancelOrderCommand(
                ownerId,
                created.order().orderNo().toLowerCase(Locale.ROOT),
                0L,
                "  MySQL cancellation  ",
                "mysql-order-cancel-trace"));
        CancelOrderResult replayed = orderCancellationService.cancel(new CancelOrderCommand(
                ownerId,
                created.order().orderNo(),
                0L,
                "retry",
                "mysql-order-cancel-retry"));

        assertTrue(cancelled.cancelledNow());
        assertFalse(replayed.cancelledNow());
        assertEquals(OrderStatus.CANCELLED, cancelled.order().status());
        assertEquals(1L, cancelled.order().version());
        assertNotNull(cancelled.order().cancelledAt());
        assertEquals(OrderStatus.CANCELLED, orderQueryService.getMine(
                ownerId, created.order().orderNo()).status());
        assertEquals("CANCELLED", jdbcTemplate.queryForObject(
                "select status from sms_order where order_no = ?",
                String.class,
                created.order().orderNo()));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from sms_order where order_no = ?",
                Long.class,
                created.order().orderNo()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log "
                        + "where order_no = ? and from_status = 'CREATED' and to_status = 'CANCELLED' "
                        + "and reason_code = 'USER_CANCELLED' and reason_message = 'MySQL cancellation' "
                        + "and operator_type = 'USER' and operator_id = ? and trace_id = 'mysql-order-cancel-trace'",
                Integer.class,
                created.order().orderNo(),
                ownerId));
        assertEquals(2, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where order_no = ?",
                Integer.class,
                created.order().orderNo()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'UNFREEZE'",
                Integer.class,
                created.order().orderNo()));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'DEBIT'",
                Integer.class,
                created.order().orderNo()));
        assertEquals(jdbcTemplate.queryForObject(
                        "select transaction_no from wallet_transaction "
                                + "where biz_no = ? and biz_type = 'FREEZE'",
                        String.class,
                        created.order().orderNo()),
                jdbcTemplate.queryForObject(
                        "select reference_transaction_no from wallet_transaction "
                                + "where biz_no = ? and biz_type = 'UNFREEZE'",
                        String.class,
                        created.order().orderNo()));
        assertEquals(new BigDecimal("10.0000"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                wallet.account().id()));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                wallet.account().id()));
        assertEquals(3L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?",
                Long.class,
                wallet.account().id()));
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username, "StrongPass123!", "MySQL order cancellation test")).id();
    }

    private SkuItem createSku(Long operatorId, String suffix) {
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                "C" + suffix.substring(0, 7),
                "+996",
                "Cancel test region",
                "Cancel Test Region",
                null,
                0,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-cancel-country"));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                "CAN_" + suffix.substring(0, 12),
                "Cancel test service",
                "Cancel Test",
                "Real MySQL order cancellation test",
                null,
                0,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "mysql-order-cancel-service"));
        return skuManagementService.create(new CreateSkuCommand(
                "CANCEL_SKU_" + suffix.substring(0, 20),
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
                "mysql-order-cancel-sku"));
    }

    private OpenWalletAccountResult recharge(Long userId, String suffix) {
        OpenWalletAccountResult wallet = walletAccountManagementService.open(
                new OpenWalletAccountCommand(
                        userId, "CNY", "127.0.0.1", "mysql-order-cancel-wallet"));
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.RECHARGE,
                "ORDER-CANCEL-" + suffix.substring(0, 16),
                new BigDecimal("10.0000"),
                "mysql-order-cancel-fund-" + suffix,
                null,
                "Order cancellation test recharge"));
        return wallet;
    }
}
