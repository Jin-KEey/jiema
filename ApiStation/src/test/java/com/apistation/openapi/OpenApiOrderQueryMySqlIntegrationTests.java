package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.SensitiveTextProtector;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_OPENAPI_ORDER_QUERY_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiOrderQueryMySqlIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final byte[] API_KEY = randomKey();
    private static final byte[] ACTIVE_MESSAGE_KEY = randomKey();
    private static final byte[] PREVIOUS_MESSAGE_KEY = randomKey();
    private static final String ORDER_BASE = "/open-api/v1/orders/";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final SensitiveTextProtector protector;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiOrderQueryMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            SensitiveTextProtector protector,
            JdbcTemplate jdbcTemplate,
            MockMvc mockMvc) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.protector = protector;
        this.jdbcTemplate = jdbcTemplate;
        this.mockMvc = mockMvc;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key", () ->
                Base64.getEncoder().encodeToString(API_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version", () ->
                "mysql-order-query-api-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key", () ->
                Base64.getEncoder().encodeToString(ACTIVE_MESSAGE_KEY));
        registry.add("apistation.message.protection.key-version", () -> "mysql-active-v2");
        registry.add("apistation.message.protection.previous-encryption-key", () ->
                Base64.getEncoder().encodeToString(PREVIOUS_MESSAGE_KEY));
        registry.add("apistation.message.protection.previous-key-version", () -> "mysql-legacy-v1");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlReadsOwnedOrderAndVersionedMessagesWithoutBusinessWritesThenCleansData()
            throws Exception {
        Long ownerId = null;
        Long otherId = null;
        String ownerClientId = null;
        String otherClientId = null;
        String countryCode = null;
        String serviceCode = null;
        String skuCode = null;
        String providerCode = null;
        String orderNo = null;
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "")
                    .toUpperCase(Locale.ROOT);
            countryCode = "Q" + suffix.substring(0, 7);
            serviceCode = "QRY_" + suffix.substring(7, 19);
            skuCode = "QUERY_SKU_" + suffix;
            providerCode = "QRY_PROVIDER_" + suffix.substring(0, 20);
            orderNo = "SOQ" + suffix;
            ownerId = register("mysql_query_owner_" + suffix.substring(0, 12));
            otherId = register("mysql_query_other_" + suffix.substring(12, 24));
            Credential owner = credential(ownerId, "owner");
            Credential other = credential(otherId, "other");
            ownerClientId = owner.clientId();
            otherClientId = other.clientId();
            Fixture fixture = insertFixture(
                    ownerId, countryCode, serviceCode, skuCode, providerCode, orderNo, suffix);

            assertEquals(18, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1", Integer.class));
            assertEquals(3, jdbcTemplate.queryForObject("""
                    select count(*) from information_schema.columns
                     where table_schema = database()
                       and ((table_name = 'sms_number' and column_name = 'phone_number_key_version')
                         or (table_name = 'sms_message' and column_name in
                             ('content_key_version', 'verification_code_key_version')))
                    """, Integer.class));

            BusinessSnapshot before = snapshot(fixture.orderId());
            SignedHeaders detailHeaders = sign(owner, ORDER_BASE + orderNo, null);
            mockMvc.perform(request(ORDER_BASE + orderNo, detailHeaders))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.orderNo").value(orderNo))
                    .andExpect(jsonPath("$.data.skuCode").value(skuCode))
                    .andExpect(jsonPath("$.data.salePrice").value("8.4321"))
                    .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                    .andExpect(content().string(not(containsString("productSkuId"))))
                    .andExpect(content().string(not(containsString("version"))))
                    .andExpect(content().string(not(containsString("provider"))));

            String messagePath = ORDER_BASE + orderNo + "/messages";
            SignedHeaders messageHeaders = sign(owner, messagePath, "page=0&size=10");
            mockMvc.perform(request(messagePath + "?page=0&size=10", messageHeaders))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(2))
                    .andExpect(jsonPath("$.data.items[0].content").value("活动密钥验证码 112233"))
                    .andExpect(jsonPath("$.data.items[0].verificationCode").value("112233"))
                    .andExpect(jsonPath("$.data.items[1].content").value("旧密钥验证码 445566"))
                    .andExpect(jsonPath("$.data.items[1].verificationCode").value("445566"))
                    .andExpect(content().string(not(containsString("ciphertext"))))
                    .andExpect(content().string(not(containsString("contentHash"))))
                    .andExpect(content().string(not(containsString("externalMessageId"))))
                    .andExpect(content().string(not(containsString(providerCode))));

            SignedHeaders deniedHeaders = sign(other, ORDER_BASE + orderNo, null);
            mockMvc.perform(request(ORDER_BASE + orderNo, deniedHeaders))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
            assertEquals(before, snapshot(fixture.orderId()));
        } finally {
            cleanup(ownerId, otherId, ownerClientId, otherClientId, orderNo,
                    skuCode, serviceCode, countryCode, providerCode);
            assertClean(ownerId, otherId, ownerClientId, otherClientId, orderNo,
                    skuCode, serviceCode, countryCode, providerCode);
        }
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username.toLowerCase(Locale.ROOT),
                "StrongPass123!",
                "MySQL Open API order query gate")).id();
    }

    private Credential credential(Long userId, String marker) {
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId, "MySQL query " + marker, 60, null,
                "127.0.0.1", "mysql-query-create-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId, created.client().clientId(), 0, List.of("127.0.0.1"),
                "query gate source", "127.0.0.1", "mysql-query-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private Fixture insertFixture(
            Long userId,
            String countryCode,
            String serviceCode,
            String skuCode,
            String providerCode,
            String orderNo,
            String suffix) throws Exception {
        jdbcTemplate.update("""
                insert into product_country (country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, '查询门禁国家', 0, 'ACTIVE', 0, b'0', now(3), now(3))
                """, countryCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        jdbcTemplate.update("""
                insert into product_service (service_code, service_name, platform_name, sort_no, status,
                    version, deleted, created_at, updated_at)
                values (?, '查询门禁服务', 'TEST', 0, 'ACTIVE', 0, b'0', now(3), now(3))
                """, serviceCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        jdbcTemplate.update("""
                insert into product_sku (sku_code, country_id, service_id, operator_code, sale_price,
                    currency, validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 8.4321, 'CNY', 1200, null, 0, 'ACTIVE', 0, b'0', now(3), now(3))
                """, skuCode, countryId, serviceId);
        Long skuId = jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
        LocalDateTime now = LocalDateTime.now().withNano(123_000_000);
        jdbcTemplate.update("""
                insert into sms_order (order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, provider_cost, currency, status,
                    idempotency_key, message_received_at, completed_at, expires_at, version,
                    created_at, updated_at)
                values (?, ?, ?, ?, ?, '查询门禁服务', 8.4321, 0.0000, 'CNY', 'COMPLETED', ?,
                    ?, ?, ?, 4, ?, ?)
                """, orderNo, userId, skuId, countryCode, serviceCode, "MYSQL-QUERY-" + suffix,
                now.plusSeconds(10), now.plusSeconds(11), now.plusSeconds(1200), now, now.plusSeconds(11));
        Long orderId = jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        jdbcTemplate.update("""
                insert into provider (provider_code, provider_name, provider_type, priority, status,
                    health_status, version, created_at, updated_at)
                values (?, '查询门禁供应商', 'MOCK', 1, 'ACTIVE', 'UP', 0, now(3), now(3))
                """, providerCode);
        Long providerId = jdbcTemplate.queryForObject(
                "select id from provider where provider_code = ?", Long.class, providerCode);
        ProtectedSensitiveText phone = protector.protect("13800138000");
        jdbcTemplate.update("""
                insert into sms_number (order_id, provider_id, country_code, phone_number_ciphertext,
                    phone_number_key_version, phone_number_masked, phone_number_hash, external_number_id,
                    status, allocated_at, expires_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, '*******8000', ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """, orderId, providerId, countryCode, phone.ciphertext(), phone.keyVersion(),
                phone.keyedHash(), "ALLOC-" + suffix, now, now.plusSeconds(1200), now, now);
        Long numberId = jdbcTemplate.queryForObject(
                "select id from sms_number where order_id = ?", Long.class, orderId);
        insertActiveMessage(orderId, numberId, providerId, now.plusSeconds(10));
        insertLegacyMessage(orderId, numberId, providerId, now.plusSeconds(10));
        return new Fixture(orderId);
    }

    private void insertActiveMessage(
            Long orderId, Long numberId, Long providerId, LocalDateTime receivedAt) {
        ProtectedSensitiveText content = protector.protect("活动密钥验证码 112233");
        ProtectedSensitiveText code = protector.protect("112233");
        jdbcTemplate.update("""
                insert into sms_message (order_id, number_id, provider_id, external_message_id, dedup_key,
                    content_ciphertext, content_key_version, content_masked, content_hash,
                    verification_code_ciphertext, verification_code_key_version, verification_code_masked,
                    received_at, created_at)
                values (?, ?, ?, 'MYSQL-ACTIVE', ?, ?, ?, '短信内容已加密', ?, ?, ?, '验证码已加密', ?, ?)
                """, orderId, numberId, providerId, sha256("MYSQL-ACTIVE"),
                content.ciphertext(), content.keyVersion(), content.keyedHash(),
                code.ciphertext(), code.keyVersion(), receivedAt, receivedAt);
    }

    private void insertLegacyMessage(
            Long orderId, Long numberId, Long providerId, LocalDateTime receivedAt) throws Exception {
        String content = "旧密钥验证码 445566";
        jdbcTemplate.update("""
                insert into sms_message (order_id, number_id, provider_id, external_message_id, dedup_key,
                    content_ciphertext, content_key_version, content_masked, content_hash,
                    verification_code_ciphertext, verification_code_key_version, verification_code_masked,
                    received_at, created_at)
                values (?, ?, ?, 'MYSQL-LEGACY', ?, ?, 'mysql-legacy-v1', '短信内容已加密', ?,
                    ?, 'mysql-legacy-v1', '验证码已加密', ?, ?)
                """, orderId, numberId, providerId, sha256("MYSQL-LEGACY"),
                legacyEncrypt(content), sha256(content), legacyEncrypt("445566"),
                receivedAt, receivedAt.plusNanos(1_000_000));
    }

    private BusinessSnapshot snapshot(Long orderId) {
        return new BusinessSnapshot(
                jdbcTemplate.queryForObject(
                        "select concat(status, ':', version, ':', updated_at) from sms_order where id = ?",
                        String.class, orderId),
                jdbcTemplate.queryForObject(
                        "select count(*) from sms_number where order_id = ?", Integer.class, orderId),
                jdbcTemplate.queryForObject(
                        "select count(*) from sms_message where order_id = ?", Integer.class, orderId),
                jdbcTemplate.queryForObject(
                        "select sum(char_length(content_ciphertext)) from sms_message where order_id = ?",
                        Long.class, orderId));
    }

    private static SignedHeaders sign(Credential credential, String path, String query) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "GET", path, query, new byte[0], timestamp, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(), timestamp, nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(String path, SignedHeaders headers) {
        return get(path)
                .with(request -> {
                    request.setRemoteAddr("127.0.0.1");
                    return request;
                })
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private static String legacyEncrypt(String value) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(PREVIOUS_MESSAGE_KEY, "AES"),
                new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] payload = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, payload, 0, iv.length);
        System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
        return "v1:" + Base64.getEncoder().encodeToString(payload);
    }

    private void cleanup(
            Long ownerId,
            Long otherId,
            String ownerClientId,
            String otherClientId,
            String orderNo,
            String skuCode,
            String serviceCode,
            String countryCode,
            String providerCode) {
        for (String clientId : new String[]{ownerClientId, otherClientId}) {
            if (clientId != null) {
                jdbcTemplate.update(
                        "delete from biz_idempotency_record where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?",
                        clientId);
                jdbcTemplate.update("""
                        delete from api_request_log
                         where api_client_id in (select id from api_client where client_id = ?)
                        """, clientId);
                jdbcTemplate.update("delete from api_client where client_id = ?", clientId);
            }
        }
        if (orderNo != null) {
            jdbcTemplate.update("""
                    delete from sms_message
                     where order_id in (select id from sms_order where order_no = ?)
                    """, orderNo);
            jdbcTemplate.update("""
                    delete from sms_number
                     where order_id in (select id from sms_order where order_no = ?)
                    """, orderNo);
            jdbcTemplate.update("""
                    delete from sms_order_status_log
                     where order_id in (select id from sms_order where order_no = ?)
                    """, orderNo);
            jdbcTemplate.update("delete from sms_order where order_no = ?", orderNo);
        }
        if (providerCode != null) {
            jdbcTemplate.update("delete from provider where provider_code = ?", providerCode);
        }
        if (skuCode != null) {
            jdbcTemplate.update("delete from product_sku where sku_code = ?", skuCode);
        }
        if (serviceCode != null) {
            jdbcTemplate.update("delete from product_service where service_code = ?", serviceCode);
        }
        if (countryCode != null) {
            jdbcTemplate.update("delete from product_country where country_code = ?", countryCode);
        }
        for (Long userId : new Long[]{ownerId, otherId}) {
            if (userId != null) {
                jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
                jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
                jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
                jdbcTemplate.update("delete from sys_user where id = ?", userId);
            }
        }
    }

    private void assertClean(
            Long ownerId,
            Long otherId,
            String ownerClientId,
            String otherClientId,
            String orderNo,
            String skuCode,
            String serviceCode,
            String countryCode,
            String providerCode) {
        for (String clientId : new String[]{ownerClientId, otherClientId}) {
            if (clientId != null) {
                assertEquals(0, count("select count(*) from api_client where client_id = ?", clientId));
                assertEquals(0, count("""
                        select count(*) from biz_idempotency_record
                         where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                        """, clientId));
            }
        }
        if (orderNo != null) {
            assertEquals(0, count("select count(*) from sms_order where order_no = ?", orderNo));
        }
        if (skuCode != null) {
            assertEquals(0, count("select count(*) from product_sku where sku_code = ?", skuCode));
        }
        if (serviceCode != null) {
            assertEquals(0, count(
                    "select count(*) from product_service where service_code = ?", serviceCode));
        }
        if (countryCode != null) {
            assertEquals(0, count(
                    "select count(*) from product_country where country_code = ?", countryCode));
        }
        if (providerCode != null) {
            assertEquals(0, count("select count(*) from provider where provider_code = ?", providerCode));
        }
        for (Long userId : new Long[]{ownerId, otherId}) {
            if (userId != null) {
                assertEquals(0, count("select count(*) from sys_user where id = ?", userId));
            }
        }
    }

    private int count(String sql, Object value) {
        return jdbcTemplate.queryForObject(sql, Integer.class, value);
    }

    private static String sha256(String value) {
        try {
            return HEX.formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(String clientId, String timestamp, String nonce, String signature) {
    }

    private record Fixture(Long orderId) {
    }

    private record BusinessSnapshot(
            String orderState,
            int numberCount,
            int messageCount,
            Long ciphertextLength) {
    }
}
