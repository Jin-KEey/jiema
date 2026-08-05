package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderQueryService;
import com.apistation.order.internal.application.OrderTimeoutJob;
import com.apistation.order.internal.application.OrderTimeoutRunResult;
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

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ActiveProfiles("dev")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "apistation.order.timeout.enabled=false")
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_ORDER_TIMEOUT_INTEGRATION_TEST",
        matches = "(?i)true")
class OrderTimeoutMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final OrderTimeoutJob timeoutJob;
    private final OrderQueryService orderQueryService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderTimeoutMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            OrderTimeoutJob timeoutJob,
            OrderQueryService orderQueryService,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.timeoutJob = timeoutJob;
        this.orderQueryService = orderQueryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void realMySqlExpiresCreatedOrderWithStableReplayHistoryAndUnfreeze() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        Long userId = null;
        Long countryId = null;
        Long serviceId = null;
        Long skuId = null;
        Long accountId = null;
        String orderNo = null;
        try {
            userId = registrationService.register(new RegisterUserCommand(
                    "order_timeout_" + suffix.substring(0, 12),
                    "StrongPass123!",
                    "MySQL order timeout test")).id();
            CountryItem country = countryManagementService.create(new CreateCountryCommand(
                    "T" + suffix.substring(0, 7),
                    "+995",
                    "Timeout test region",
                    "Timeout Test Region",
                    null,
                    0,
                    CountryStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-order-timeout-country"));
            countryId = country.id();
            ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                    "TIMEOUT_" + suffix.substring(0, 12),
                    "Timeout test service",
                    "Timeout Test",
                    "Real MySQL timeout test",
                    null,
                    0,
                    ServiceStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-order-timeout-service"));
            serviceId = service.id();
            SkuItem sku = skuManagementService.create(new CreateSkuCommand(
                    "TIMEOUT_SKU_" + suffix.substring(0, 20),
                    country.id(),
                    service.id(),
                    "ANY",
                    new BigDecimal("6.7890"),
                    "CNY",
                    1200,
                    10,
                    0,
                    SkuStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-order-timeout-sku"));
            skuId = sku.id();
            OpenWalletAccountResult wallet = walletAccountManagementService.open(
                    new OpenWalletAccountCommand(
                            userId, "CNY", "127.0.0.1", "mysql-order-timeout-wallet"));
            accountId = wallet.account().id();
            walletLedger.post(new WalletPostingCommand(
                    userId,
                    "CNY",
                    WalletTransactionType.RECHARGE,
                    "ORDER-TIMEOUT-" + suffix.substring(0, 16),
                    new BigDecimal("10.0000"),
                    "mysql-order-timeout-fund-" + suffix,
                    null,
                    "Order timeout test recharge"));
            CreateOrderResult created = orderQueryFixture(userId, sku.id(), suffix);
            orderNo = created.order().orderNo();
            jdbcTemplate.update(
                    "update sms_order set created_at = ?, expires_at = ? where order_no = ?",
                    LocalDateTime.now().minusMinutes(21),
                    LocalDateTime.now().minusMinutes(1),
                    orderNo);

            assertEquals(new OrderTimeoutRunResult(1, 1, 0, 0), timeoutJob.runOnce(10, 10));
            assertEquals(new OrderTimeoutRunResult(0, 0, 0, 0), timeoutJob.runOnce(10, 10));

            assertEquals(OrderStatus.EXPIRED, orderQueryService.getMine(userId, orderNo).status());
            assertEquals(1L, jdbcTemplate.queryForObject(
                    "select version from sms_order where order_no = ?", Long.class, orderNo));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from sms_order_status_log "
                            + "where order_no = ? and from_status = 'CREATED' and to_status = 'EXPIRED' "
                            + "and reason_code = 'ORDER_EXPIRED' and operator_type = 'SYSTEM' "
                            + "and operator_id is null and trace_id is null",
                    Integer.class,
                    orderNo));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from wallet_transaction "
                            + "where biz_no = ? and biz_type = 'UNFREEZE'",
                    Integer.class,
                    orderNo));
            assertEquals(new BigDecimal("10.0000"), jdbcTemplate.queryForObject(
                    "select available_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                    "select frozen_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(distinct index_name) from information_schema.statistics "
                            + "where table_schema = database() and table_name = 'sms_order' "
                            + "and index_name = 'idx_sms_order_status_expire'",
                    Integer.class));
        } finally {
            cleanup(userId, countryId, serviceId, skuId, accountId, orderNo);
        }
    }

    private CreateOrderResult orderQueryFixture(Long userId, Long skuId, String suffix) {
        return orderCreationService.create(new CreateOrderCommand(
                userId,
                skuId,
                "mysql-order-timeout-create-" + suffix,
                "127.0.0.1",
                "mysql-order-timeout-create"));
    }

    private void cleanup(
            Long userId,
            Long countryId,
            Long serviceId,
            Long skuId,
            Long accountId,
            String orderNo) {
        if (orderNo != null) {
            jdbcTemplate.update("delete from sms_order_status_log where order_no = ?", orderNo);
            jdbcTemplate.update("delete from sms_order where order_no = ?", orderNo);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from wallet_transaction where user_id = ?", userId);
        }
        if (accountId != null) {
            jdbcTemplate.update("delete from wallet_account where id = ?", accountId);
        }
        if (skuId != null) {
            jdbcTemplate.update("delete from product_sku where id = ?", skuId);
        }
        if (serviceId != null) {
            jdbcTemplate.update("delete from product_service where id = ?", serviceId);
        }
        if (countryId != null) {
            jdbcTemplate.update("delete from product_country where id = ?", countryId);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
            jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user where id = ?", userId);
        }
    }
}
