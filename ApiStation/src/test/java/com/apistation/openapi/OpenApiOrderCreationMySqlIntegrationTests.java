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
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_OPENAPI_ORDER_CREATE_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiOrderCreationMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String ORDERS_PATH = "/open-api/v1/orders";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiOrderCreationMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            JdbcTemplate jdbcTemplate,
            MockMvc mockMvc) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.jdbcTemplate = jdbcTemplate;
        this.mockMvc = mockMvc;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version",
                () -> "mysql-open-order-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlSerializesTwoClientsAndKeepsOrderFundsIdempotentThenCleansFixtures()
            throws Exception {
        Long userId = null;
        Long accountId = null;
        String firstClientId = null;
        String secondClientId = null;
        String countryCode = null;
        String serviceCode = null;
        String firstSkuCode = null;
        String secondSkuCode = null;
        String orderNo = null;
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "")
                    .toUpperCase(Locale.ROOT);
            countryCode = "O" + suffix.substring(0, 7);
            serviceCode = "ORD_" + suffix.substring(7, 19);
            firstSkuCode = "OPEN_ORDER_A_" + suffix;
            secondSkuCode = "OPEN_ORDER_B_" + suffix;
            userId = registrationService.register(new RegisterUserCommand(
                    "mysql_ord_" + suffix.substring(0, 16).toLowerCase(Locale.ROOT),
                    "StrongPass123!",
                    "MySQL Open API order gate")).id();
            Credential firstClient = credential(userId, "one");
            Credential secondClient = credential(userId, "two");
            firstClientId = firstClient.clientId();
            secondClientId = secondClient.clientId();
            insertCatalog(countryCode, serviceCode, firstSkuCode, secondSkuCode);
            accountId = insertWallet(userId);

            assertEquals(18, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));

            String body = orderBody(firstSkuCode, "mysql-open-order-" + suffix);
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
                orderNo = first.orderNo();
            } finally {
                executor.shutdownNow();
            }

            assertEquals(1, countWhere(
                    "select count(*) from sms_order where user_id = ?", userId));
            assertEquals("CREATED", jdbcTemplate.queryForObject(
                    "select status from sms_order where order_no = ?", String.class, orderNo));
            assertEquals(new BigDecimal("12.3456"), jdbcTemplate.queryForObject(
                    "select sale_price from sms_order where order_no = ?",
                    BigDecimal.class,
                    orderNo));
            assertEquals(1, countWhere(
                    "select count(*) from sms_order_status_log where order_no = ?",
                    orderNo));
            assertEquals(1, countWhere("""
                    select count(*) from wallet_transaction
                    where biz_type = 'FREEZE' and biz_no = ?
                    """, orderNo));
            assertEquals(new BigDecimal("37.6544"), jdbcTemplate.queryForObject(
                    "select available_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(new BigDecimal("12.3456"), jdbcTemplate.queryForObject(
                    "select frozen_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(0, countWhere("""
                    select count(*) from sms_order_provider_attempt
                    where order_id = (select id from sms_order where order_no = ?)
                    """, orderNo));
            assertEquals(1, nonceCount(firstClient.clientId(), firstHeaders.nonce()));
            assertEquals(1, nonceCount(secondClient.clientId(), secondHeaders.nonce()));

            jdbcTemplate.update(
                    "update product_sku set status = 'INACTIVE' where sku_code = ?",
                    firstSkuCode);
            SignedHeaders replayHeaders = sign(firstClient, body);
            mockMvc.perform(request(body, replayHeaders))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.orderNo").value(orderNo));

            String conflictBody = orderBody(
                    secondSkuCode,
                    "mysql-open-order-" + suffix);
            SignedHeaders conflictHeaders = sign(secondClient, conflictBody);
            mockMvc.perform(request(conflictBody, conflictHeaders))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_IDEMPOTENCY_CONFLICT"));

            jdbcTemplate.update("""
                    update wallet_account
                    set available_balance = 1.0000, version = version + 1
                    where id = ?
                    """, accountId);
            String insufficientBody = orderBody(
                    secondSkuCode,
                    "mysql-open-order-insufficient-" + suffix);
            SignedHeaders insufficientHeaders = sign(firstClient, insufficientBody);
            mockMvc.perform(request(insufficientBody, insufficientHeaders))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_INSUFFICIENT_BALANCE"));

            assertEquals(1, countWhere(
                    "select count(*) from sms_order where user_id = ?", userId));
            assertEquals(1, countWhere(
                    "select count(*) from sms_order_status_log where order_no = ?", orderNo));
            assertEquals(1, countWhere("""
                    select count(*) from wallet_transaction
                    where user_id = ? and biz_type = 'FREEZE'
                    """, userId));
            assertEquals(new BigDecimal("12.3456"), jdbcTemplate.queryForObject(
                    "select frozen_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(1, nonceCount(firstClient.clientId(), replayHeaders.nonce()));
            assertEquals(1, nonceCount(secondClient.clientId(), conflictHeaders.nonce()));
            assertEquals(1, nonceCount(firstClient.clientId(), insufficientHeaders.nonce()));
        } finally {
            cleanup(
                    userId,
                    firstClientId,
                    secondClientId,
                    countryCode,
                    serviceCode,
                    firstSkuCode,
                    secondSkuCode);
        }
        assertClean(
                userId,
                firstClientId,
                secondClientId,
                countryCode,
                serviceCode,
                firstSkuCode,
                secondSkuCode);
    }

    private Credential credential(Long userId, String marker) {
        ApiClientSecretIssueResult created = managementService.create(
                new CreateApiClientCommand(
                        userId,
                        "MySQL Open API order " + marker,
                        60,
                        null,
                        "127.0.0.1",
                        "mysql-open-order-client-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId,
                created.client().clientId(),
                0,
                List.of("127.0.0.1"),
                "real database order gate",
                "127.0.0.1",
                "mysql-open-order-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private void insertCatalog(
            String countryCode,
            String serviceCode,
            String firstSkuCode,
            String secondSkuCode) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'Order Gate Country', 0, 'ACTIVE', 0, false, now(3), now(3))
                """, countryCode);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'Order Gate Service', 0, 'ACTIVE', 0, false, now(3), now(3))
                """, serviceCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 12.3456, 'CNY', 1200, 5, 1,
                        'ACTIVE', 0, false, now(3), now(3))
                """, firstSkuCode, countryId, serviceId);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'MOBILE', 20.0000, 'CNY', 1200, null, 2,
                        'ACTIVE', 0, false, now(3), now(3))
                """, secondSkuCode, countryId, serviceId);
    }

    private Long insertWallet(Long userId) {
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 50.0000, 0.0000, 'ACTIVE', 0, now(3), now(3))
                """, userId);
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private HttpResult concurrentRequest(
            String body,
            SignedHeaders headers,
            CountDownLatch ready,
            CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        MvcResult result = mockMvc.perform(request(body, headers)).andReturn();
        return new HttpResult(
                result.getResponse().getStatus(),
                JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderNo"));
    }

    private void cleanup(
            Long userId,
            String firstClientId,
            String secondClientId,
            String countryCode,
            String serviceCode,
            String firstSkuCode,
            String secondSkuCode) {
        for (String clientId : new String[]{firstClientId, secondClientId}) {
            if (clientId != null) {
                jdbcTemplate.update("""
                        delete from biz_idempotency_record
                        where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                        """, clientId);
                jdbcTemplate.update("""
                        delete from api_request_log
                        where api_client_id in (select id from api_client where client_id = ?)
                        """, clientId);
                jdbcTemplate.update("delete from api_client where client_id = ?", clientId);
            }
        }
        if (userId != null) {
            jdbcTemplate.update("""
                    delete from sms_order_status_log
                    where order_id in (select id from sms_order where user_id = ?)
                    """, userId);
            jdbcTemplate.update("delete from wallet_transaction where user_id = ?", userId);
            jdbcTemplate.update("delete from sms_order where user_id = ?", userId);
            jdbcTemplate.update("delete from wallet_account where user_id = ?", userId);
        }
        if (firstSkuCode != null || secondSkuCode != null) {
            jdbcTemplate.update(
                    "delete from product_sku where sku_code in (?, ?)",
                    firstSkuCode,
                    secondSkuCode);
        }
        if (serviceCode != null) {
            jdbcTemplate.update("delete from product_service where service_code = ?", serviceCode);
        }
        if (countryCode != null) {
            jdbcTemplate.update("delete from product_country where country_code = ?", countryCode);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
            jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user where id = ?", userId);
        }
    }

    private void assertClean(
            Long userId,
            String firstClientId,
            String secondClientId,
            String countryCode,
            String serviceCode,
            String firstSkuCode,
            String secondSkuCode) {
        for (String clientId : new String[]{firstClientId, secondClientId}) {
            if (clientId != null) {
                assertEquals(0, countWhere(
                        "select count(*) from api_client where client_id = ?", clientId));
                assertEquals(0, countWhere("""
                        select count(*) from biz_idempotency_record
                        where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                        """, clientId));
            }
        }
        if (userId != null) {
            assertEquals(0, countWhere(
                    "select count(*) from sms_order where user_id = ?", userId));
            assertEquals(0, countWhere(
                    "select count(*) from wallet_account where user_id = ?", userId));
            assertEquals(0, countWhere(
                    "select count(*) from sys_user where id = ?", userId));
        }
        if (firstSkuCode != null || secondSkuCode != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from product_sku where sku_code in (?, ?)",
                    Integer.class,
                    firstSkuCode,
                    secondSkuCode));
        }
        if (serviceCode != null) {
            assertEquals(0, countWhere(
                    "select count(*) from product_service where service_code = ?", serviceCode));
        }
        if (countryCode != null) {
            assertEquals(0, countWhere(
                    "select count(*) from product_country where country_code = ?", countryCode));
        }
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE'
                  and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private int countWhere(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, Integer.class, argument);
    }

    private static SignedHeaders sign(Credential credential, String body) throws Exception {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "POST", ORDERS_PATH, null, bodyBytes, timestamp, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(),
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(
            String body,
            SignedHeaders headers) {
        return post(ORDERS_PATH)
                .with(request -> {
                    request.setRemoteAddr("127.0.0.1");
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

    private static String orderBody(String skuCode, String idempotencyKey) {
        return """
                {"skuCode":"%s","idempotencyKey":"%s"}
                """.formatted(skuCode, idempotencyKey).strip();
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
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
