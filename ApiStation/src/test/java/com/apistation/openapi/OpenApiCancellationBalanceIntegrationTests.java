package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import com.apistation.order.api.CustomerOrderCancelCommand;
import com.apistation.order.api.CustomerOrderCanceller;
import com.apistation.order.api.OrderMessageCompletion;
import com.apistation.order.api.OrderMessageCompletionCommand;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
class OpenApiCancellationBalanceIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String BALANCE_PATH = "/open-api/v1/wallet/balance";
    private static final String ORDER_PATH = "/open-api/v1/orders/";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final OrderCreationService orderCreationService;
    private final CustomerOrderCanceller orderCanceller;
    private final OrderMessageCompletion orderCompletion;

    @Autowired
    OpenApiCancellationBalanceIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            OrderCreationService orderCreationService,
            CustomerOrderCanceller orderCanceller,
            OrderMessageCompletion orderCompletion) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.orderCreationService = orderCreationService;
        this.orderCanceller = orderCanceller;
        this.orderCompletion = orderCompletion;
    }

    @Test
    void balanceReturnsExactOwnedPublicFieldsAndNeverCreatesMissingAccount() throws Exception {
        Long ownerId = register("balance-owner");
        Credential owner = credential(ownerId, "balance-owner");
        insertWallet(ownerId, "12.3456", "7.6544");

        SignedHeaders defaultHeaders = sign(owner, "GET", BALANCE_PATH, null, "");
        mockMvc.perform(signedGet(BALANCE_PATH, defaultHeaders))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.availableBalance").value("12.3456"))
                .andExpect(jsonPath("$.data.frozenBalance").value("7.6544"))
                .andExpect(jsonPath("$.data.totalBalance").value("20.0000"))
                .andExpect(content().string(not(containsString("accountId"))))
                .andExpect(content().string(not(containsString("userId"))))
                .andExpect(content().string(not(containsString("version"))))
                .andExpect(content().string(not(containsString("status"))));

        Long missingUserId = register("balance-missing");
        Credential missing = credential(missingUserId, "balance-missing");
        SignedHeaders missingHeaders = sign(missing, "GET", BALANCE_PATH, null, "");
        mockMvc.perform(signedGet(BALANCE_PATH, missingHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_NOT_FOUND"));
        assertEquals(1, count("wallet_account"));

        SignedHeaders invalidHeaders = sign(owner, "GET", BALANCE_PATH, "currency=CN", "");
        mockMvc.perform(signedGet(BALANCE_PATH + "?currency=CN", invalidHeaders))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(BALANCE_PATH).with(user("website-session")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void signedCancellationEnforcesOwnershipAndIsResourceIdempotent() throws Exception {
        Fixture fixture = fixture("cancel-owned", OrderStatus.CREATED);
        Long otherId = register("cancel-other");
        Credential other = credential(otherId, "cancel-other");
        String path = ORDER_PATH + fixture.orderNo() + "/cancel";

        String foreignBody = cancelBody("not mine");
        SignedHeaders foreignHeaders = sign(other, "POST", path, null, foreignBody);
        mockMvc.perform(signedPost(path, foreignBody, foreignHeaders))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        String firstBody = cancelBody("  no longer needed  ");
        SignedHeaders firstHeaders = sign(fixture.credential(), "POST", path, null, firstBody);
        mockMvc.perform(signedPost(path, firstBody, firstHeaders))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.orderNo").value(fixture.orderNo()))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledAt").isNotEmpty())
                .andExpect(jsonPath("$.data.replayed").value(false))
                .andExpect(content().string(not(containsString("version"))))
                .andExpect(content().string(not(containsString("userId"))))
                .andExpect(content().string(not(containsString("transaction"))));

        String replayBody = cancelBody("must not replace first reason");
        SignedHeaders replayHeaders = sign(fixture.credential(), "POST", path, null, replayBody);
        mockMvc.perform(signedPost(path, replayBody, replayHeaders))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.replayed").value(true));

        assertEquals("CANCELLED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals("no longer needed", stringValue("""
                select reason_message from sms_order_status_log
                 where order_no = ? and reason_code = 'USER_CANCELLED'
                """, fixture.orderNo()));
        assertEquals(1, countWhere("""
                select count(*) from sms_order_status_log
                 where order_no = ? and reason_code = 'USER_CANCELLED'
                """, fixture.orderNo()));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
    }

    @Test
    void cancellationCoversEveryReservedStateAndRejectsEveryOtherActiveOrTerminalState() throws Exception {
        for (OrderStatus cancellable : List.of(
                OrderStatus.CREATED,
                OrderStatus.ALLOCATING,
                OrderStatus.NUMBER_ALLOCATED,
                OrderStatus.WAITING_MESSAGE)) {
            Fixture fixture = fixture("allow-" + cancellable.name(), cancellable);
            String path = ORDER_PATH + fixture.orderNo() + "/cancel";
            String body = cancelBody("cancel " + cancellable.name());
            SignedHeaders headers = sign(fixture.credential(), "POST", path, null, body);
            mockMvc.perform(signedPost(path, body, headers))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.status").value("CANCELLED"));
            assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        }

        for (OrderStatus rejected : List.of(
                OrderStatus.MESSAGE_RECEIVED,
                OrderStatus.COMPLETED,
                OrderStatus.EXPIRED,
                OrderStatus.FAILED,
                OrderStatus.REFUNDED)) {
            Fixture fixture = fixture("reject-" + rejected.name(), rejected);
            String path = ORDER_PATH + fixture.orderNo() + "/cancel";
            String body = cancelBody("reject " + rejected.name());
            SignedHeaders headers = sign(fixture.credential(), "POST", path, null, body);
            mockMvc.perform(signedPost(path, body, headers))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));
            assertEquals(rejected.name(), stringValue(
                    "select status from sms_order where order_no = ?", fixture.orderNo()));
            assertEquals(0, transactionCount(fixture.orderNo(), "UNFREEZE"));
        }

        Fixture invalid = fixture("invalid-reason", OrderStatus.CREATED);
        String invalidPath = ORDER_PATH + invalid.orderNo() + "/cancel";
        String invalidBody = cancelBody(" ");
        SignedHeaders invalidHeaders = sign(
                invalid.credential(), "POST", invalidPath, null, invalidBody);
        mockMvc.perform(signedPost(invalidPath, invalidBody, invalidHeaders))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(invalidPath)
                        .with(SecurityMockMvcRequestPostProcessors.user("website-session"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody("website")))
                .andExpect(status().isUnauthorized());
        assertEquals(0, transactionCount(invalid.orderNo(), "UNFREEZE"));
    }

    @Test
    void cancellationAndMessageCompletionRaceConsumeFrozenFundsExactlyOnce() throws Exception {
        Fixture fixture = fixture("cancel-message-race", OrderStatus.WAITING_MESSAGE);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        RaceResult cancellation;
        RaceResult completion;
        try {
            Future<RaceResult> cancelFuture = executor.submit(() -> race(
                    () -> orderCanceller.cancel(new CustomerOrderCancelCommand(
                            fixture.userId(), fixture.orderNo(), "race cancellation", "race-cancel")),
                    ready,
                    start));
            Future<RaceResult> completionFuture = executor.submit(() -> race(
                    () -> orderCompletion.complete(new OrderMessageCompletionCommand(
                            fixture.userId(),
                            fixture.orderNo(),
                            LocalDateTime.now(),
                            LocalDateTime.now().plusNanos(1_000_000))),
                    ready,
                    start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            cancellation = cancelFuture.get(15, TimeUnit.SECONDS);
            completion = completionFuture.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, (cancellation.succeeded() ? 1 : 0) + (completion.succeeded() ? 1 : 0));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE")
                + transactionCount(fixture.orderNo(), "DEBIT"));
        assertEquals(2, countWhere(
                "select count(*) from wallet_transaction where biz_no = ?", fixture.orderNo()));
        String status = stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo());
        if (cancellation.succeeded()) {
            assertEquals("CANCELLED", status);
            assertEquals("ORDER_NOT_READY_FOR_MESSAGE", completion.errorCode());
            assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
        } else {
            assertEquals("COMPLETED", status);
            assertEquals("ORDER_NOT_CANCELLABLE", cancellation.errorCode());
            assertBalances(fixture.accountId(), "7.0000", "0.0000", 2L);
        }
    }

    private Fixture fixture(String marker, OrderStatus status) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
        Long userId = register(marker + "-" + suffix);
        Credential credential = credential(userId, marker + "-" + suffix);
        Long skuId = insertCatalog(suffix);
        Long accountId = insertWallet(userId, "10.0000", "0.0000");
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                userId,
                skuId,
                "P6-007-" + marker + "-" + suffix,
                "127.0.0.1",
                "fixture-" + suffix));
        String orderNo = created.order().orderNo();
        if (status != OrderStatus.CREATED) {
            jdbcTemplate.update(
                    "update sms_order set status = ? where order_no = ?",
                    status.name(),
                    orderNo);
        }
        return new Fixture(userId, credential, accountId, orderNo);
    }

    private Long register(String marker) {
        String normalized = marker.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
        if (normalized.length() > 40) {
            normalized = normalized.substring(0, 40);
        }
        return registrationService.register(new RegisterUserCommand(
                normalized + "_" + UUID.randomUUID().toString().substring(0, 8),
                "StrongPass123!",
                "P6-007 integration test")).id();
    }

    private Credential credential(Long userId, String marker) {
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                marker.substring(0, Math.min(marker.length(), 100)),
                60,
                null,
                "127.0.0.1",
                "p6-007-create"));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId,
                created.client().clientId(),
                0,
                List.of("127.0.0.1"),
                "P6-007 test source",
                "127.0.0.1",
                "p6-007-whitelist"));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private Long insertCatalog(String suffix) {
        String countryCode = "C" + suffix.substring(0, 7);
        String serviceCode = "SVC_" + suffix;
        String skuCode = "P6007_SKU_" + suffix;
        jdbcTemplate.update("""
                insert into product_country (country_code, name_cn, sort_no, status, version,
                    deleted, created_at, updated_at)
                values (?, 'P6-007 国家', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """, countryCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        jdbcTemplate.update("""
                insert into product_service (service_code, service_name, platform_name, sort_no, status,
                    version, deleted, created_at, updated_at)
                values (?, 'P6-007 服务', 'TEST', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, serviceCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        jdbcTemplate.update("""
                insert into product_sku (sku_code, country_id, service_id, operator_code, sale_price,
                    currency, validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 3.0000, 'CNY', 1200, null, 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, countryId, serviceId);
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private Long insertWallet(
            Long userId,
            String availableBalance,
            String frozenBalance) {
        jdbcTemplate.update("""
                insert into wallet_account (user_id, currency, available_balance, frozen_balance,
                    status, version, created_at, updated_at)
                values (?, 'CNY', ?, ?, 'ACTIVE', 0, current_timestamp, current_timestamp)
                """, userId, new BigDecimal(availableBalance), new BigDecimal(frozenBalance));
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private RaceResult race(
            ThrowingOperation operation,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            operation.run();
            return new RaceResult(true, null);
        } catch (BusinessException exception) {
            return new RaceResult(false, exception.errorCode().code());
        }
    }

    private static SignedHeaders sign(
            Credential credential,
            String method,
            String path,
            String query,
            String body) throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "");
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                method, path, query, bodyBytes, timestamp, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(),
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder signedGet(String path, SignedHeaders headers) {
        return signed(get(path), headers);
    }

    private static MockHttpServletRequestBuilder signedPost(
            String path,
            String body,
            SignedHeaders headers) {
        return signed(post(path).contentType(MediaType.APPLICATION_JSON).content(body), headers);
    }

    private static MockHttpServletRequestBuilder signed(
            MockHttpServletRequestBuilder request,
            SignedHeaders headers) {
        return request
                .with(servletRequest -> {
                    servletRequest.setRemoteAddr("127.0.0.1");
                    return servletRequest;
                })
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private static String cancelBody(String reason) {
        return "{\"reason\":\"" + reason + "\"}";
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private int countWhere(String sql, Object value) {
        return jdbcTemplate.queryForObject(sql, Integer.class, value);
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject("""
                select count(*) from wallet_transaction
                 where biz_no = ? and biz_type = ?
                """, Integer.class, orderNo, type);
    }

    private String stringValue(String sql, Object value) {
        return jdbcTemplate.queryForObject(sql, String.class, value);
    }

    private void assertBalances(
            Long accountId,
            String available,
            String frozen,
            long version) {
        assertEquals(new BigDecimal(available), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(new BigDecimal(frozen), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(version, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?",
                Long.class,
                accountId));
    }

    @FunctionalInterface
    private interface ThrowingOperation {
        void run();
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(String clientId, String timestamp, String nonce, String signature) {
    }

    private record Fixture(Long userId, Credential credential, Long accountId, String orderNo) {
    }

    private record RaceResult(boolean succeeded, String errorCode) {
    }
}
