package com.apistation.message;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.message.api.ReceiveSmsCommand;
import com.apistation.message.api.ReceiveSmsResult;
import com.apistation.message.api.SmsMessageReceiver;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_MESSAGE_RECEIPT_INTEGRATION_TEST",
        matches = "(?i)true")
class MessageReceiptMySqlIntegrationTests {

    private static final String MESSAGE_CONTENT = "MySQL 门禁验证码 246810";

    private final UserRegistrationService registrationService;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final WalletAccountManagementService walletAccountManagementService;
    private final WalletLedger walletLedger;
    private final OrderCreationService orderCreationService;
    private final SmsMessageReceiver messageReceiver;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    MessageReceiptMySqlIntegrationTests(
            UserRegistrationService registrationService,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            WalletAccountManagementService walletAccountManagementService,
            WalletLedger walletLedger,
            OrderCreationService orderCreationService,
            SmsMessageReceiver messageReceiver,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.walletAccountManagementService = walletAccountManagementService;
        this.walletLedger = walletLedger;
        this.orderCreationService = orderCreationService;
        this.messageReceiver = messageReceiver;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void messageProtection(DynamicPropertyRegistry registry) {
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key", () -> testKey());
    }

    @Test
    void realMySqlStoresOneEncryptedMessageAndCompletesAndDebitsOnce() {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        Long userId = null;
        Long countryId = null;
        Long serviceId = null;
        Long skuId = null;
        Long accountId = null;
        Long providerId = null;
        String orderNo = null;
        try {
            userId = registrationService.register(new RegisterUserCommand(
                    "message_it_" + suffix.substring(0, 12),
                    "StrongPass123!",
                    "MySQL message receipt test")).id();
            CountryItem country = countryManagementService.create(new CreateCountryCommand(
                    "M" + suffix.substring(0, 7),
                    "+994",
                    "Message test region",
                    "Message Test Region",
                    null,
                    0,
                    CountryStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-message-country"));
            countryId = country.id();
            ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                    "MESSAGE_" + suffix.substring(0, 12),
                    "Message test service",
                    "Message Test",
                    "Real MySQL message receipt test",
                    null,
                    0,
                    ServiceStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-message-service"));
            serviceId = service.id();
            SkuItem sku = skuManagementService.create(new CreateSkuCommand(
                    "MESSAGE_SKU_" + suffix.substring(0, 20),
                    country.id(),
                    service.id(),
                    "ANY",
                    new BigDecimal("7.5000"),
                    "CNY",
                    1200,
                    10,
                    0,
                    SkuStatus.ACTIVE,
                    userId,
                    "127.0.0.1",
                    "mysql-message-sku"));
            skuId = sku.id();
            OpenWalletAccountResult wallet = walletAccountManagementService.open(
                    new OpenWalletAccountCommand(
                            userId, "CNY", "127.0.0.1", "mysql-message-wallet"));
            accountId = wallet.account().id();
            walletLedger.post(new WalletPostingCommand(
                    userId,
                    "CNY",
                    WalletTransactionType.RECHARGE,
                    "MESSAGE-TEST-" + suffix.substring(0, 16),
                    new BigDecimal("20.0000"),
                    "mysql-message-recharge-" + suffix,
                    null,
                    "Message receipt test recharge"));
            CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                    userId,
                    sku.id(),
                    "mysql-message-order-" + suffix,
                    "127.0.0.1",
                    "mysql-message-order"));
            orderNo = created.order().orderNo();

            String providerCode = "MSG_" + suffix.substring(0, 16);
            jdbcTemplate.update("""
                    insert into provider (
                        provider_code, provider_name, provider_type, priority, status,
                        health_status, version, created_at, updated_at)
                    values (?, 'Message MySQL test', 'MOCK', 1, 'ACTIVE', 'UP', 0,
                        current_timestamp(3), current_timestamp(3))
                    """, providerCode);
            providerId = jdbcTemplate.queryForObject(
                    "select id from provider where provider_code = ?", Long.class, providerCode);
            Long orderId = jdbcTemplate.queryForObject(
                    "select id from sms_order where order_no = ?", Long.class, orderNo);
            LocalDateTime now = LocalDateTime.now();
            jdbcTemplate.update(
                    "update sms_order set status = 'WAITING_MESSAGE', current_provider_id = ?, "
                            + "allocated_at = ?, updated_at = ? where id = ?",
                    providerId, now.minusMinutes(2), now, orderId);
            String allocationId = "ALLOC-" + suffix;
            jdbcTemplate.update("""
                    insert into sms_number (
                        order_id, provider_id, country_code, phone_number_ciphertext,
                        phone_number_masked, phone_number_hash, external_number_id, status,
                        allocated_at, expires_at, created_at, updated_at)
                    values (?, ?, ?, 'v1:mysql-gate-fixture', '***8100', ?, ?, 'ACTIVE',
                        ?, ?, ?, ?)
                    """, orderId, providerId, country.countryCode(), "a".repeat(64), allocationId,
                    now.minusMinutes(2), now.plusMinutes(10), now.minusMinutes(2), now.minusMinutes(2));

            ReceiveSmsCommand command = new ReceiveSmsCommand(
                    providerCode,
                    allocationId,
                    "MESSAGE-" + suffix,
                    MESSAGE_CONTENT,
                    Instant.now().minusSeconds(1));
            ReceiveSmsResult first = messageReceiver.receive(command);
            ReceiveSmsResult replay = messageReceiver.receive(command);

            assertFalse(first.replayed());
            assertTrue(first.orderCompletedNow());
            assertTrue(replay.replayed());
            assertFalse(replay.orderCompletedNow());
            assertEquals("COMPLETED", jdbcTemplate.queryForObject(
                    "select status from sms_order where order_no = ?", String.class, orderNo));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from sms_message where order_id = ?", Integer.class, orderId));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'DEBIT'",
                    Integer.class,
                    orderNo));
            assertEquals(2, jdbcTemplate.queryForObject(
                    "select count(*) from sms_order_status_log where order_no = ? "
                            + "and reason_code in ('MESSAGE_RECEIVED', 'ORDER_COMPLETED')",
                    Integer.class,
                    orderNo));
            assertEquals(new BigDecimal("12.5000"), jdbcTemplate.queryForObject(
                    "select available_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                    "select frozen_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            String ciphertext = jdbcTemplate.queryForObject(
                    "select content_ciphertext from sms_message where order_id = ?",
                    String.class,
                    orderId);
            assertTrue(ciphertext.startsWith("v2:"));
            assertFalse(ciphertext.contains(MESSAGE_CONTENT));
            assertFalse(ciphertext.contains("246810"));
            assertEquals(2, jdbcTemplate.queryForObject(
                    "select count(distinct index_name) from information_schema.statistics "
                            + "where table_schema = database() and table_name = 'sms_message' "
                            + "and index_name in ('uk_sms_message_dedup', "
                            + "'uk_sms_message_provider_external')",
                    Integer.class));
        } finally {
            cleanup(userId, countryId, serviceId, skuId, accountId, providerId, orderNo);
        }
    }

    private void cleanup(
            Long userId,
            Long countryId,
            Long serviceId,
            Long skuId,
            Long accountId,
            Long providerId,
            String orderNo) {
        if (orderNo != null) {
            jdbcTemplate.update("delete from sms_message where order_id = "
                    + "(select id from sms_order where order_no = ?)", orderNo);
            jdbcTemplate.update("delete from sms_number where order_id = "
                    + "(select id from sms_order where order_no = ?)", orderNo);
            jdbcTemplate.update("delete from sms_order_status_log where order_no = ?", orderNo);
            jdbcTemplate.update("delete from sms_order where order_no = ?", orderNo);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from wallet_transaction where user_id = ?", userId);
        }
        if (accountId != null) {
            jdbcTemplate.update("delete from wallet_account where id = ?", accountId);
        }
        if (providerId != null) {
            jdbcTemplate.update("delete from provider where id = ?", providerId);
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

    private static String testKey() {
        byte[] key = new byte[32];
        for (int index = 0; index < key.length; index++) {
            key[index] = (byte) (index + 41);
        }
        return Base64.getEncoder().encodeToString(key);
    }
}
