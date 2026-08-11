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
import com.apistation.order.api.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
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
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.signature.allowed-clock-skew=5m",
        "apistation.openapi.signature.nonce-retention=15m"
})
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/openapi-client-cleanup.sql",
                "/sql/order-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/order-schema.sql",
                "/sql/message-schema.sql",
                "/sql/openapi-client-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = {
                "/sql/openapi-client-cleanup.sql",
                "/sql/order-cleanup.sql"
        },
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class OpenApiOrderQueryIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String ORDER_PATH = "/open-api/v1/orders/";
    private static final String MESSAGE_CONTENT = "您的验证码是 654321";
    private static final byte[] ACTIVE_KEY = key((byte) 0x21);
    private static final byte[] PREVIOUS_KEY = key((byte) 0x41);

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final SensitiveTextProtector protector;

    @Autowired
    OpenApiOrderQueryIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            SensitiveTextProtector protector) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.protector = protector;
    }

    @DynamicPropertySource
    static void messageProtection(DynamicPropertyRegistry registry) {
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key", () ->
                Base64.getEncoder().encodeToString(ACTIVE_KEY));
        registry.add("apistation.message.protection.key-version", () -> "active-v2");
        registry.add("apistation.message.protection.previous-encryption-key", () ->
                Base64.getEncoder().encodeToString(PREVIOUS_KEY));
        registry.add("apistation.message.protection.previous-key-version", () -> "legacy-v1");
    }

    @Test
    void detailEnforcesOwnershipAndExposesAllStatusesWithoutInternalFields() throws Exception {
        Long owner = register("query-owner");
        Long other = register("query-other");
        Credential ownerCredential = credential(owner, "query-owner");
        Credential otherCredential = credential(other, "query-other");
        Long skuId = insertCatalog("QUERY_SKU", "7.2500");
        String orderNo = insertOrder(owner, skuId, "QUERY_ORDER", "CREATED");

        for (OrderStatus status : OrderStatus.values()) {
            jdbcTemplate.update("update sms_order set status = ? where order_no = ?", status.name(), orderNo);
            SignedHeaders headers = sign(ownerCredential, "GET", ORDER_PATH + orderNo, null);
            mockMvc.perform(request(ORDER_PATH + orderNo, headers))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.data.orderNo").value(orderNo))
                    .andExpect(jsonPath("$.data.skuCode").value("QUERY_SKU"))
                    .andExpect(jsonPath("$.data.status").value(status.name()))
                    .andExpect(content().string(not(containsString("userId"))))
                    .andExpect(content().string(not(containsString("productSkuId"))))
                    .andExpect(content().string(not(containsString("version"))))
                    .andExpect(content().string(not(containsString("idempotencyKey"))))
                    .andExpect(content().string(not(containsString("provider"))));
        }

        SignedHeaders otherHeaders = sign(otherCredential, "GET", ORDER_PATH + orderNo, null);
        mockMvc.perform(request(ORDER_PATH + orderNo, otherHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get(ORDER_PATH + orderNo).with(user("website-session")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void messagesDecryptContentAndCodeWithStablePaginationAndNoSensitiveStorageLeak() throws Exception {
        Long owner = register("message-owner");
        Credential credential = credential(owner, "message-owner");
        Long skuId = insertCatalog("MESSAGE_QUERY_SKU", "1.0000");
        String orderNo = insertOrder(owner, skuId, "MESSAGE_QUERY_ORDER", "COMPLETED");
        seedProviderAndNumber(orderNo, "ALLOC-QUERY");
        insertMessage(orderNo, "EXT-1", MESSAGE_CONTENT,
                LocalDateTime.of(2026, 8, 2, 12, 0, 0, 100_000_000));
        insertMessage(orderNo, "EXT-2", "您的验证码是 111222",
                LocalDateTime.of(2026, 8, 2, 12, 0, 0, 100_000_000));
        insertMessage(orderNo, "EXT-3", "登录代码 333444",
                LocalDateTime.of(2026, 8, 2, 12, 0, 0, 200_000_000));

        SignedHeaders firstHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", "page=0&size=2");
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages?page=0&size=2", firstHeaders))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].content").value(MESSAGE_CONTENT))
                .andExpect(jsonPath("$.data.items[0].verificationCode").value("654321"))
                .andExpect(jsonPath("$.data.items[1].verificationCode").value("111222"))
                .andExpect(content().string(not(containsString("contentCiphertext"))))
                .andExpect(content().string(not(containsString("contentHash"))))
                .andExpect(content().string(not(containsString("externalMessageId"))))
                .andExpect(content().string(not(containsString("providerId"))))
                .andExpect(content().string(not(containsString("EXT-1"))));

        SignedHeaders secondHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", "page=1&size=2");
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages?page=1&size=2", secondHeaders))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].content").value("登录代码 333444"))
                .andExpect(jsonPath("$.data.items[0].verificationCode").value("333444"));

        SignedHeaders emptyHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", null);
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages", emptyHeaders))
                .andExpect(status().isOk());
    }

    @Test
    void previousKeyDecryptsLegacyPayloadAndUnknownVersionFailsClosed() throws Exception {
        Long owner = register("message-key-window");
        Credential credential = credential(owner, "message-key-window");
        Long skuId = insertCatalog("MESSAGE_KEY_SKU", "1.0000");
        String orderNo = insertOrder(owner, skuId, "MESSAGE_KEY_ORDER", "COMPLETED");
        seedProviderAndNumber(orderNo, "ALLOC-KEY");
        insertLegacyMessage(orderNo, "EXT-LEGACY", "旧密钥验证码 246810");

        SignedHeaders legacyHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", null);
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages", legacyHeaders))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].content").value("旧密钥验证码 246810"))
                .andExpect(jsonPath("$.data.items[0].verificationCode").value("246810"));

        jdbcTemplate.update(
                "update sms_message set content_key_version = 'missing-v9' where external_message_id = 'EXT-LEGACY'");
        SignedHeaders unknownHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", null);
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages", unknownHeaders))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MESSAGE_PROTECTION_UNAVAILABLE"));
    }

    @Test
    void emptyMessagesAndInvalidPagingHaveStableSemantics() throws Exception {
        Long owner = register("message-empty");
        Credential credential = credential(owner, "message-empty");
        Long skuId = insertCatalog("EMPTY_QUERY_SKU", "1.0000");
        String orderNo = insertOrder(owner, skuId, "EMPTY_QUERY_ORDER", "WAITING_MESSAGE");
        SignedHeaders emptyHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", null);
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages", emptyHeaders))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0));

        SignedHeaders invalidHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", "page=0&size=101");
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages?page=0&size=101", invalidHeaders))
                .andExpect(status().isBadRequest());

        SignedHeaders missingHeaders = sign(
                credential, "GET", ORDER_PATH + "SO-NOT-FOUND/messages", null);
        mockMvc.perform(request(ORDER_PATH + "SO-NOT-FOUND/messages", missingHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void expiredOrderAndMessagesAreHiddenWithoutCreatingAHistoryEvent() throws Exception {
        Long owner = register("expired-query");
        Credential credential = credential(owner, "expired-query");
        Long skuId = insertCatalog("EXPIRED_QUERY_SKU", "1.0000");
        String orderNo = insertOrder(owner, skuId, "EXPIRED_QUERY_ORDER", "COMPLETED");
        jdbcTemplate.update(
                "update sms_order set created_at = ?, message_received_at = ?, expires_at = ? "
                        + "where order_no = ?",
                LocalDateTime.now().minusMinutes(21),
                LocalDateTime.now().minusMinutes(20),
                LocalDateTime.now().plusHours(1),
                orderNo);

        SignedHeaders detailHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo, null);
        mockMvc.perform(request(ORDER_PATH + orderNo, detailHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        SignedHeaders messageHeaders = sign(
                credential, "GET", ORDER_PATH + orderNo + "/messages", null);
        mockMvc.perform(request(ORDER_PATH + orderNo + "/messages", messageHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where order_no = ?",
                Integer.class,
                orderNo));
    }

    private Long register(String marker) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return registrationService.register(new RegisterUserCommand(
                "oq_" + marker + "_" + suffix,
                "StrongPass123!",
                "Open API query test")).id();
    }

    private Credential credential(Long userId, String marker) {
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId, "Open API query " + marker, 60, null,
                "127.0.0.1", "open-query-create-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId, created.client().clientId(), 0, List.of("127.0.0.1"),
                "query source restriction", "127.0.0.1", "open-query-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private Long insertCatalog(String skuCode, String price) {
        jdbcTemplate.update("""
                insert into product_country (country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('CN', 'China', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('QUERY', 'Query Service', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_sku (sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                select ?, c.id, s.id, 'ANY', ?, 'CNY', 1200, null, 0, 'ACTIVE', 0, false,
                       current_timestamp, current_timestamp
                from product_country c cross join product_service s
                where c.country_code = 'CN' and s.service_code = 'QUERY'
                """, skuCode, new BigDecimal(price));
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private String insertOrder(Long userId, Long skuId, String orderNo, String status) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        jdbcTemplate.update("""
                insert into sms_order (order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, provider_cost, currency, status,
                    idempotency_key, client_ip, expires_at, version, created_at, updated_at)
                values (?, ?, ?, 'CN', 'QUERY', 'Query Service', 1.0000, null, 'CNY', ?,
                    ?, '127.0.0.1', ?, 0, ?, ?)
                """, orderNo, userId, skuId, status, "query-key-" + orderNo,
                now.plusSeconds(1200), now, now);
        return orderNo;
    }

    private void seedProviderAndNumber(String orderNo, String allocationId) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        Long orderId = jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        jdbcTemplate.update("""
                insert into provider (provider_code, provider_name, provider_type, priority, status,
                    health_status, version, created_at, updated_at)
                values ('QUERY-MOCK', 'Query Mock', 'MOCK', 1, 'ACTIVE', 'UP', 0,
                    current_timestamp, current_timestamp)
                """);
        Long providerId = jdbcTemplate.queryForObject(
                "select id from provider where provider_code = 'QUERY-MOCK'", Long.class);
        ProtectedSensitiveText phone = protector.protect("13800138000");
        jdbcTemplate.update("""
                insert into sms_number (order_id, provider_id, provider_attempt_id, country_code,
                    phone_number_ciphertext, phone_number_key_version, phone_number_masked, phone_number_hash,
                    external_number_id, status, allocated_at, expires_at, created_at, updated_at)
                values (?, ?, null, 'CN', ?, ?, '*******8000', ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """, orderId, providerId, phone.ciphertext(), phone.keyVersion(), phone.keyedHash(),
                allocationId, now, now.plusSeconds(1200), now, now);
    }

    private void insertMessage(
            String orderNo,
            String externalId,
            String content,
            LocalDateTime receivedAt) {
        Long orderId = jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        Long numberId = jdbcTemplate.queryForObject(
                "select id from sms_number where order_id = ?", Long.class, orderId);
        Long providerId = jdbcTemplate.queryForObject(
                "select provider_id from sms_number where id = ?", Long.class, numberId);
        ProtectedSensitiveText protectedContent = protector.protect(content);
        ProtectedSensitiveText protectedCode = protector.protect(
                content.substring(content.length() - 6));
        String dedup = sha256(externalId);
        jdbcTemplate.update("""
                insert into sms_message (order_id, number_id, provider_id, external_message_id, dedup_key,
                    content_ciphertext, content_key_version, content_masked, content_hash,
                    verification_code_ciphertext, verification_code_key_version, verification_code_masked,
                    received_at, created_at)
                values (?, ?, ?, ?, ?, ?, ?, '短信内容已加密', ?, ?, ?, '验证码已加密', ?, current_timestamp)
                """, orderId, numberId, providerId, externalId, dedup,
                protectedContent.ciphertext(), protectedContent.keyVersion(), protectedContent.keyedHash(),
                protectedCode.ciphertext(), protectedCode.keyVersion(), receivedAt);
    }

    private void insertLegacyMessage(String orderNo, String externalId, String content) throws Exception {
        Long orderId = jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        Long numberId = jdbcTemplate.queryForObject(
                "select id from sms_number where order_id = ?", Long.class, orderId);
        Long providerId = jdbcTemplate.queryForObject(
                "select provider_id from sms_number where id = ?", Long.class, numberId);
        String ciphertext = legacyEncrypt(content, PREVIOUS_KEY);
        String code = content.substring(content.length() - 6);
        String codeCiphertext = legacyEncrypt(code, PREVIOUS_KEY);
        jdbcTemplate.update("""
                insert into sms_message (order_id, number_id, provider_id, external_message_id, dedup_key,
                    content_ciphertext, content_key_version, content_masked, content_hash,
                    verification_code_ciphertext, verification_code_key_version, verification_code_masked,
                    received_at, created_at)
                values (?, ?, ?, ?, ?, ?, 'legacy-v1', '短信内容已加密', ?, ?, 'legacy-v1', '验证码已加密',
                    current_timestamp, current_timestamp)
                """, orderId, numberId, providerId, externalId, sha256(externalId),
                ciphertext, sha256(content), codeCiphertext);
    }

    private MockHttpServletRequestBuilder request(String path, SignedHeaders headers) {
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

    private static SignedHeaders sign(
            Credential credential,
            String method,
            String path,
            String query) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                method, path, query, new byte[0], timestamp, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(), timestamp, nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static String legacyEncrypt(String value, byte[] key) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] payload = new byte[iv.length + encrypted.length];
        System.arraycopy(iv, 0, payload, 0, iv.length);
        System.arraycopy(encrypted, 0, payload, iv.length, encrypted.length);
        return "v1:" + Base64.getEncoder().encodeToString(payload);
    }

    private static String sha256(String value) {
        try {
            return HEX.formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static byte[] key(byte seed) {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) (seed + i);
        }
        return key;
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(String clientId, String timestamp, String nonce, String signature) {
    }
}
