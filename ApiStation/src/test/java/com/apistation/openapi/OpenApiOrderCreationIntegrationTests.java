package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
                "/sql/openapi-client-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = {
                "/sql/openapi-client-cleanup.sql",
                "/sql/order-cleanup.sql"
        },
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class OpenApiOrderCreationIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String ORDERS_PATH = "/open-api/v1/orders";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;

    @Autowired
    OpenApiOrderCreationIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
    }

    @Test
    void signedCreateReturnsPublicSnapshotAndFreezesExactFunds() throws Exception {
        Long userId = register("open_order_success");
        Credential credential = credential(userId, "success", List.of("127.0.0.1"));
        insertCatalog("OPEN_ORDER_ONE", "12.3456", 3, "ACTIVE");
        Long accountId = insertWallet(userId, "20.0000");
        String body = orderBody("open_order_one", "business-success-key");
        SignedHeaders headers = sign(credential, body);

        MvcResult result = mockMvc.perform(request(body, headers, "127.0.0.1"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.skuCode").value("OPEN_ORDER_ONE"))
                .andExpect(jsonPath("$.data.countryCode").value("CN"))
                .andExpect(jsonPath("$.data.serviceCode").value("OPENORDER"))
                .andExpect(jsonPath("$.data.serviceName").value("Open Order"))
                .andExpect(jsonPath("$.data.salePrice").value("12.3456"))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andExpect(jsonPath("$.data.expiresAt").exists())
                .andExpect(jsonPath("$.data.createdAt").exists())
                .andExpect(content().string(not(containsString("\"id\""))))
                .andExpect(content().string(not(containsString("userId"))))
                .andExpect(content().string(not(containsString("productSkuId"))))
                .andExpect(content().string(not(containsString("version"))))
                .andExpect(content().string(not(containsString("provider"))))
                .andExpect(content().string(not(containsString(credential.secret()))))
                .andReturn();
        String orderNo = JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderNo");

        assertEquals("CREATED", stringValue(
                "select status from sms_order where order_no = ?", orderNo));
        assertEquals("business-success-key", stringValue(
                "select idempotency_key from sms_order where order_no = ?", orderNo));
        assertEquals(new BigDecimal("7.6544"), money(
                "select available_balance from wallet_account where id = ?", accountId));
        assertEquals(new BigDecimal("12.3456"), money(
                "select frozen_balance from wallet_account where id = ?", accountId));
        assertEquals(1, countWhere(
                "select count(*) from wallet_transaction where biz_type = 'FREEZE' and biz_no = ?",
                orderNo));
        assertEquals(1, countWhere(
                "select count(*) from sms_order_status_log where order_no = ? and reason_code = 'ORDER_CREATED'",
                orderNo));
        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
    }

    @Test
    void businessReplayAcrossClientsReturnsOriginalAndDifferentSkuConflicts() throws Exception {
        Long userId = register("open_order_replay");
        Credential firstClient = credential(userId, "replay-one", List.of("127.0.0.1"));
        Credential secondClient = credential(userId, "replay-two", List.of("127.0.0.1"));
        insertCatalog("OPEN_ORDER_ONE", "2.0000", 5, "ACTIVE");
        insertSku("OPEN_ORDER_TWO", "MOBILE", "3.0000", null, "ACTIVE");
        insertWallet(userId, "20.0000");
        String firstBody = orderBody("OPEN_ORDER_ONE", "shared-business-key");

        SignedHeaders createdHeaders = sign(firstClient, firstBody);
        MvcResult created = mockMvc.perform(request(firstBody, createdHeaders, "127.0.0.1"))
                .andExpect(status().isCreated())
                .andReturn();
        String orderNo = JsonPath.read(created.getResponse().getContentAsString(), "$.data.orderNo");
        jdbcTemplate.update(
                "update product_sku set status = 'INACTIVE' where sku_code = 'OPEN_ORDER_ONE'");

        SignedHeaders replayHeaders = sign(secondClient, firstBody);
        mockMvc.perform(request(firstBody, replayHeaders, "127.0.0.1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(orderNo));

        String conflictBody = orderBody("OPEN_ORDER_TWO", "shared-business-key");
        SignedHeaders conflictHeaders = sign(secondClient, conflictBody);
        mockMvc.perform(request(conflictBody, conflictHeaders, "127.0.0.1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_IDEMPOTENCY_CONFLICT"));

        assertEquals(1, count("sms_order"));
        assertEquals(1, count("sms_order_status_log"));
        assertEquals(1, count("wallet_transaction"));
        assertEquals(1, nonceCount(firstClient.clientId(), createdHeaders.nonce()));
        assertEquals(1, nonceCount(secondClient.clientId(), replayHeaders.nonce()));
        assertEquals(1, nonceCount(secondClient.clientId(), conflictHeaders.nonce()));
    }

    @Test
    void concurrentRequestsFromTwoClientsOfSameUserCreateAndFreezeOnce() throws Exception {
        Long userId = register("open_order_concurrent");
        Credential firstClient = credential(userId, "concurrent-one", List.of("127.0.0.1"));
        Credential secondClient = credential(userId, "concurrent-two", List.of("127.0.0.1"));
        insertCatalog("OPEN_ORDER_ONE", "4.0000", 5, "ACTIVE");
        insertWallet(userId, "20.0000");
        String body = orderBody("OPEN_ORDER_ONE", "concurrent-business-key");
        SignedHeaders firstHeaders = sign(firstClient, body);
        SignedHeaders secondHeaders = sign(secondClient, body);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<HttpResult>> futures = List.of(
                    executor.submit(() -> concurrentRequest(
                            body, firstHeaders, ready, start)),
                    executor.submit(() -> concurrentRequest(
                            body, secondHeaders, ready, start)));
            ready.await();
            start.countDown();
            HttpResult first = futures.get(0).get();
            HttpResult second = futures.get(1).get();

            assertEquals(List.of(200, 201), List.of(first.status(), second.status()).stream()
                    .sorted()
                    .toList());
            assertEquals(first.orderNo(), second.orderNo());
            assertEquals(1, count("sms_order"));
            assertEquals(1, count("sms_order_status_log"));
            assertEquals(1, count("wallet_transaction"));
            assertEquals(new BigDecimal("16.0000"), money(
                    "select available_balance from wallet_account where user_id = ?", userId));
            assertEquals(new BigDecimal("4.0000"), money(
                    "select frozen_balance from wallet_account where user_id = ?", userId));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void endpointReusesSignatureWhitelistAndNonceBeforeBusinessCreation() throws Exception {
        Long userId = register("open_order_security");
        Credential credential = credential(userId, "security", List.of("203.0.113.0/24"));
        insertCatalog("OPEN_ORDER_ONE", "1.0000", null, "ACTIVE");
        insertWallet(userId, "10.0000");
        String body = orderBody("OPEN_ORDER_ONE", "security-business-key");

        mockMvc.perform(post(ORDERS_PATH)
                        .with(SecurityMockMvcRequestPostProcessors.user("website-user").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));

        SignedHeaders headers = sign(credential, body);
        mockMvc.perform(request(body, headers, "198.51.100.8")
                        .header("X-Forwarded-For", "203.0.113.8"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        assertEquals(0, nonceCount(credential.clientId(), headers.nonce()));
        assertEquals(0, count("sms_order"));

        mockMvc.perform(request(body, headers, "203.0.113.8"))
                .andExpect(status().isCreated());
        mockMvc.perform(request(body, headers, "203.0.113.8"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
        assertEquals(1, count("sms_order"));
        assertEquals(1, count("wallet_transaction"));
    }

    @Test
    void invalidUnavailableInsufficientAndLimitedRequestsKeepFundsConsistent()
            throws Exception {
        Long userId = register("open_order_failures");
        Credential credential = credential(userId, "failures", List.of("127.0.0.1"));
        insertCatalog("OPEN_ORDER_ONE", "2.0000", 1, "ACTIVE");
        insertSku("OPEN_ORDER_INACTIVE", "MOBILE", "1.0000", null, "INACTIVE");
        Long accountId = insertWallet(userId, "1.0000");

        assertBusinessFailure(
                credential,
                orderBody("!", "invalid-code-key"),
                400,
                "ORDER_INVALID_CREATE_REQUEST");
        assertBusinessFailure(
                credential,
                orderBody("OPEN_ORDER_INACTIVE", "inactive-key"),
                409,
                "ORDER_PRODUCT_UNAVAILABLE");
        assertBusinessFailure(
                credential,
                orderBody("OPEN_ORDER_ONE", "insufficient-key"),
                409,
                "ORDER_INSUFFICIENT_BALANCE");
        assertEquals(0, count("sms_order"));
        assertEquals(0, count("wallet_transaction"));
        assertEquals(new BigDecimal("1.0000"), money(
                "select available_balance from wallet_account where id = ?", accountId));
        assertEquals(new BigDecimal("0.0000"), money(
                "select frozen_balance from wallet_account where id = ?", accountId));

        jdbcTemplate.update(
                "update wallet_account set available_balance = 10.0000 where id = ?",
                accountId);
        String firstBody = orderBody("OPEN_ORDER_ONE", "limit-first-key");
        mockMvc.perform(signedRequest(credential, firstBody, "127.0.0.1"))
                .andExpect(status().isCreated());
        assertBusinessFailure(
                credential,
                orderBody("OPEN_ORDER_ONE", "limit-second-key"),
                409,
                "ORDER_DAILY_LIMIT_EXCEEDED");

        assertEquals(1, count("sms_order"));
        assertEquals(1, count("sms_order_status_log"));
        assertEquals(1, count("wallet_transaction"));
        assertEquals(new BigDecimal("8.0000"), money(
                "select available_balance from wallet_account where id = ?", accountId));
        assertEquals(new BigDecimal("2.0000"), money(
                "select frozen_balance from wallet_account where id = ?", accountId));
    }

    private void assertBusinessFailure(
            Credential credential,
            String body,
            int expectedStatus,
            String expectedCode) throws Exception {
        SignedHeaders headers = sign(credential, body);
        mockMvc.perform(request(body, headers, "127.0.0.1"))
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").value(expectedCode));
        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
    }

    private HttpResult concurrentRequest(
            String body,
            SignedHeaders headers,
            CountDownLatch ready,
            CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        MvcResult result = mockMvc.perform(request(body, headers, "127.0.0.1"))
                .andReturn();
        return new HttpResult(
                result.getResponse().getStatus(),
                JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderNo"));
    }

    private MockHttpServletRequestBuilder signedRequest(
            Credential credential,
            String body,
            String sourceIp) throws Exception {
        return request(body, sign(credential, body), sourceIp);
    }

    private Long register(String marker) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return registrationService.register(new RegisterUserCommand(
                "oo_" + marker + "_" + suffix,
                "StrongPass123!",
                "Open API order test")).id();
    }

    private Credential credential(Long userId, String marker, List<String> whitelist) {
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "Open API order " + marker,
                60,
                null,
                "127.0.0.1",
                "open-order-create-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId,
                created.client().clientId(),
                0,
                whitelist,
                "order source restriction",
                "127.0.0.1",
                "open-order-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private void insertCatalog(
            String skuCode,
            String price,
            Integer dailyLimit,
            String status) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('CN', 'China', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('OPENORDER', 'Open Order', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """);
        insertSku(skuCode, "ANY", price, dailyLimit, status);
    }

    private void insertSku(
            String skuCode,
            String operatorCode,
            String price,
            Integer dailyLimit,
            String status) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                select ?, c.id, s.id, ?, ?, 'CNY', 1200, ?, 0, ?, 0, false,
                       current_timestamp, current_timestamp
                from product_country c cross join product_service s
                where c.country_code = 'CN' and s.service_code = 'OPENORDER'
                """, skuCode, operatorCode, new BigDecimal(price), dailyLimit, status);
    }

    private Long insertWallet(Long userId, String availableBalance) {
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', ?, 0.0000, 'ACTIVE', 0,
                    current_timestamp, current_timestamp)
                """, userId, new BigDecimal(availableBalance));
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private static SignedHeaders sign(Credential credential, String body) throws Exception {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "POST",
                ORDERS_PATH,
                null,
                bodyBytes,
                timestamp,
                nonce,
                credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(),
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(
            String body,
            SignedHeaders headers,
            String sourceIp) {
        return post(ORDERS_PATH)
                .with(request -> {
                    request.setRemoteAddr(sourceIp);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8))
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE'
                  and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private int countWhere(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, Integer.class, argument);
    }

    private String stringValue(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, String.class, argument);
    }

    private BigDecimal money(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, BigDecimal.class, argument);
    }

    private static String orderBody(String skuCode, String idempotencyKey) {
        return """
                {"skuCode":"%s","idempotencyKey":"%s"}
                """.formatted(skuCode, idempotencyKey).strip();
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(
            String clientId,
            String timestamp,
            String nonce,
            String signature) {
    }

    private record HttpResult(int status, String orderNo) {
    }
}
