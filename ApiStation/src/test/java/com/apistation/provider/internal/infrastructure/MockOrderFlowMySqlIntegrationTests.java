package com.apistation.provider.internal.infrastructure;

import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.provider.internal.application.SmsOrderFlowOutcome;
import com.apistation.provider.internal.application.SmsOrderFlowService;
import com.apistation.provider.internal.application.ProviderRegistrationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(MockOrderFlowIntegrationTests.ControlledMockConfiguration.class)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_MOCK_ORDER_FLOW_INTEGRATION_TEST",
        matches = "(?i)true")
class MockOrderFlowMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();

    private final JdbcTemplate jdbcTemplate;
    private final OrderCreationService orderCreationService;
    private final SmsOrderFlowService flowService;
    private final ProviderRegistrationService providerRegistrationService;
    private final MockOrderFlowIntegrationTests.ScenarioControl scenarios;

    @Autowired
    MockOrderFlowMySqlIntegrationTests(
            JdbcTemplate jdbcTemplate,
            OrderCreationService orderCreationService,
            SmsOrderFlowService flowService,
            ProviderRegistrationService providerRegistrationService,
            MockOrderFlowIntegrationTests.ScenarioControl scenarios) {
        this.jdbcTemplate = jdbcTemplate;
        this.orderCreationService = orderCreationService;
        this.flowService = flowService;
        this.providerRegistrationService = providerRegistrationService;
        this.scenarios = scenarios;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.provider.mock.message-delay", () -> "0s");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
    }

    @Test
    void realMySqlCompletesAndDeduplicatesSuccessAndRestoresNoStockFunds() throws Exception {
        boolean providerExisted = countBy(
                "select count(*) from provider where provider_code = 'MOCK'") > 0;
        Long mockProviderId = providerRegistrationService.requireActive("MOCK");
        List<Fixture> fixtures = new ArrayList<>();
        try {
            scenarios.set(MockSmsProviderScenario.SUCCESS);
            Fixture success = fixture("mysql_success");
            fixtures.add(success);
            assertEquals(SmsOrderFlowOutcome.COMPLETED,
                    flowService.execute(success.orderNo(), mockProviderId).outcome());
            assertEquals(SmsOrderFlowOutcome.TERMINAL,
                    flowService.execute(success.orderNo(), mockProviderId).outcome());

            assertEquals("COMPLETED", text(
                    "select status from sms_order where id = ?", success.orderId()));
            assertEquals(1, countForOrder("sms_order_provider_attempt", success.orderId()));
            assertEquals(1, countForOrder("sms_number", success.orderId()));
            assertEquals(1, countForOrder("sms_message", success.orderId()));
            assertEquals(6, countForOrder("sms_order_status_log", success.orderId()));
            assertEquals(1, transactionCount(success.orderNo(), "DEBIT"));
            assertEquals(new BigDecimal("7.0000"), balance(success.accountId(), "available_balance"));
            assertEquals(new BigDecimal("0.0000"), balance(success.accountId(), "frozen_balance"));
            String phoneCiphertext = text(
                    "select phone_number_ciphertext from sms_number where order_id = ?", success.orderId());
        assertTrue(phoneCiphertext.startsWith("v2:"));
            assertTrue(decrypt(phoneCiphertext).startsWith(MockSmsProvider.TEST_NUMBER_PREFIX));
            assertFalse(phoneCiphertext.contains(MockSmsProvider.TEST_NUMBER_PREFIX));

            scenarios.set(MockSmsProviderScenario.NO_STOCK);
            Fixture noStock = fixture("mysql_no_stock");
            fixtures.add(noStock);
            assertEquals(SmsOrderFlowOutcome.FAILED,
                    flowService.execute(noStock.orderNo(), mockProviderId).outcome());
            assertEquals("FAILED", text(
                    "select status from sms_order where id = ?", noStock.orderId()));
            assertEquals(0, countForOrder("sms_number", noStock.orderId()));
            assertEquals(1, transactionCount(noStock.orderNo(), "UNFREEZE"));
            assertEquals(0, transactionCount(noStock.orderNo(), "DEBIT"));
            assertEquals(new BigDecimal("10.0000"), balance(noStock.accountId(), "available_balance"));
            assertEquals(new BigDecimal("0.0000"), balance(noStock.accountId(), "frozen_balance"));

            assertEquals(1, countBy("""
                    select count(distinct index_name)
                      from information_schema.statistics
                     where table_schema = database()
                       and table_name = 'sms_number'
                       and index_name = 'uk_sms_number_order'
                    """));
            assertEquals(1, countBy("""
                    select count(distinct index_name)
                      from information_schema.statistics
                     where table_schema = database()
                       and table_name = 'sms_order_provider_attempt'
                       and index_name = 'uk_sms_provider_attempt_sequence'
                    """));
        } finally {
            for (Fixture fixture : fixtures.reversed()) {
                cleanup(fixture);
            }
            if (!providerExisted) {
                jdbcTemplate.update("""
                        delete from provider
                         where provider_code = 'MOCK'
                           and not exists (select 1 from sms_order where current_provider_id = provider.id)
                           and not exists (select 1 from sms_number where provider_id = provider.id)
                           and not exists (select 1 from sms_order_provider_attempt where provider_id = provider.id)
                        """);
            }
            for (Fixture fixture : fixtures) {
                assertEquals(0, countBy(
                        "select count(*) from sys_user where id = " + fixture.userId()));
                assertEquals(0, countBy(
                        "select count(*) from sms_order where id = " + fixture.orderId()));
                assertEquals(0, countBy(
                        "select count(*) from wallet_transaction where user_id = " + fixture.userId()));
            }
        }
    }

    private Fixture fixture(String label) {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        String username = "flow_mysql_" + suffix.substring(0, 12).toLowerCase(Locale.ROOT);
        String countryCode = "M" + suffix.substring(0, 7);
        String serviceCode = "MFLOW_" + suffix.substring(0, 12);
        String skuCode = "MSKU_" + suffix.substring(0, 12);
        jdbcTemplate.update("""
                insert into sys_user (
                    username, password_hash, nickname, user_type, status, real_name_status,
                    login_failed_count, version, deleted, created_at, updated_at)
                values (?, '{noop}unused', ?, 'NORMAL', 'ACTIVE', 'UNVERIFIED',
                    0, 0, b'0', current_timestamp(3), current_timestamp(3))
                """, username, label);
        Long userId = jdbcTemplate.queryForObject(
                "select id from sys_user where username = ?", Long.class, username);
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values (?, 'MySQL流程国家', 0, 'ACTIVE', 0, b'0', current_timestamp(3), current_timestamp(3))
                """, countryCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'MySQL流程服务', 'Mock', 0, 'ACTIVE', 0, b'0',
                    current_timestamp(3), current_timestamp(3))
                """, serviceCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 3.0000, 'CNY', 1200, null, 0, 'ACTIVE', 0, b'0',
                    current_timestamp(3), current_timestamp(3))
                """, skuCode, countryId, serviceId);
        Long skuId = jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 10.0000, 0.0000, 'ACTIVE', 0,
                    current_timestamp(3), current_timestamp(3))
                """, userId);
        Long accountId = jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ?", Long.class, userId);
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                userId, skuId, "MYSQL-FLOW-" + suffix, "127.0.0.1", "mysql-flow-gate"));
        return new Fixture(
                userId, countryId, serviceId, skuId, accountId,
                created.order().id(), created.order().orderNo());
    }

    private void cleanup(Fixture fixture) {
        jdbcTemplate.update("delete from sms_message where order_id = ?", fixture.orderId());
        jdbcTemplate.update("delete from sms_number where order_id = ?", fixture.orderId());
        jdbcTemplate.update("delete from sms_order_provider_attempt where order_id = ?", fixture.orderId());
        jdbcTemplate.update("delete from sms_order_status_log where order_id = ?", fixture.orderId());
        jdbcTemplate.update("delete from sms_order where id = ?", fixture.orderId());
        jdbcTemplate.update("delete from wallet_transaction where user_id = ?", fixture.userId());
        jdbcTemplate.update("delete from wallet_account where id = ?", fixture.accountId());
        jdbcTemplate.update("delete from product_sku where id = ?", fixture.skuId());
        jdbcTemplate.update("delete from product_service where id = ?", fixture.serviceId());
        jdbcTemplate.update("delete from product_country where id = ?", fixture.countryId());
        jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", fixture.userId());
        jdbcTemplate.update("delete from sys_login_log where user_id = ?", fixture.userId());
        jdbcTemplate.update("delete from sys_user_role where user_id = ?", fixture.userId());
        jdbcTemplate.update("delete from sys_user where id = ?", fixture.userId());
    }

    private int countForOrder(String table, Long orderId) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where order_id = ?", Integer.class, orderId);
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = ?",
                Integer.class,
                orderNo,
                type);
    }

    private BigDecimal balance(Long accountId, String column) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from wallet_account where id = ?", BigDecimal.class, accountId);
    }

    private String text(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, String.class, argument);
    }

    private int countBy(String sql) {
        return jdbcTemplate.queryForObject(sql, Integer.class);
    }

    private static String decrypt(String protectedValue) throws Exception {
        byte[] payload = Base64.getDecoder().decode(protectedValue.substring(3));
        byte[] iv = java.util.Arrays.copyOfRange(payload, 0, 12);
        byte[] ciphertext = java.util.Arrays.copyOfRange(payload, 12, payload.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(TEST_KEY, "AES"), new GCMParameterSpec(128, iv));
        if (protectedValue.startsWith("v2:")) {
            cipher.updateAAD("apistation:message:v2:v1"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return new String(cipher.doFinal(ciphertext), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record Fixture(
            Long userId,
            Long countryId,
            Long serviceId,
            Long skuId,
            Long accountId,
            Long orderId,
            String orderNo) {
    }
}
