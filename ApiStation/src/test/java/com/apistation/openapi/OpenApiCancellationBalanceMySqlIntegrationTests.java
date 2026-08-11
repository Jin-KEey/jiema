package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import com.apistation.order.api.OrderMessageCompletion;
import com.apistation.order.api.OrderMessageCompletionCommand;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_OPENAPI_CANCEL_BALANCE_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiCancellationBalanceMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String BALANCE_PATH = "/open-api/v1/wallet/balance";
    private static final String ORDER_PATH = "/open-api/v1/orders/";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final OrderCreationService orderCreationService;
    private final OrderMessageCompletion orderCompletion;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiCancellationBalanceMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            OrderCreationService orderCreationService,
            OrderMessageCompletion orderCompletion,
            JdbcTemplate jdbcTemplate,
            MockMvc mockMvc) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.orderCreationService = orderCreationService;
        this.orderCompletion = orderCompletion;
        this.jdbcTemplate = jdbcTemplate;
        this.mockMvc = mockMvc;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version",
                () -> "mysql-open-cancel-balance-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlKeepsCancellationBalanceAndCompletionRaceConsistentThenCleansFixtures()
            throws Exception {
        Long ownerId = null;
        Long otherId = null;
        Long accountId = null;
        String countryCode = null;
        String serviceCode = null;
        String skuCode = null;
        List<String> clientIds = new ArrayList<>();
        List<String> orderNos = new ArrayList<>();
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "")
                    .toUpperCase(Locale.ROOT);
            countryCode = "C" + suffix.substring(0, 7);
            serviceCode = "CB_" + suffix.substring(7, 19);
            skuCode = "P6007_MYSQL_" + suffix;
            ownerId = register("mysql_p6007_owner_" + suffix.substring(0, 12));
            otherId = register("mysql_p6007_other_" + suffix.substring(12, 24));
            Credential first = credential(ownerId, "one");
            Credential second = credential(ownerId, "two");
            Credential other = credential(otherId, "other");
            clientIds.add(first.clientId());
            clientIds.add(second.clientId());
            clientIds.add(other.clientId());
            Long skuId = insertCatalog(countryCode, serviceCode, skuCode);
            accountId = insertWallet(ownerId);

            assertEquals(18, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));
            assertEquals(2, jdbcTemplate.queryForObject("""
                    select count(distinct index_name)
                      from information_schema.statistics
                     where table_schema = database()
                       and ((table_name = 'wallet_transaction'
                             and index_name = 'uk_wallet_transaction_idempotency')
                         or (table_name = 'sms_order'
                             and index_name = 'uk_sms_order_no'))
                    """, Integer.class));

            String cancelOrderNo = createOrder(ownerId, skuId, "cancel", suffix);
            orderNos.add(cancelOrderNo);
            SignedHeaders beforeBalance = sign(first, "GET", BALANCE_PATH, null, "");
            mockMvc.perform(signedGet(BALANCE_PATH, beforeBalance))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.currency").value("CNY"))
                    .andExpect(jsonPath("$.data.availableBalance").value("16.5679"))
                    .andExpect(jsonPath("$.data.frozenBalance").value("3.4321"))
                    .andExpect(jsonPath("$.data.totalBalance").value("20.0000"))
                    .andExpect(content().string(not(containsString("accountId"))))
                    .andExpect(content().string(not(containsString("version"))));

            SignedHeaders missingBalance = sign(other, "GET", BALANCE_PATH, null, "");
            mockMvc.perform(signedGet(BALANCE_PATH, missingBalance))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_NOT_FOUND"));
            assertEquals(1, countWhere(
                    "select count(*) from wallet_account where user_id = ?", ownerId));
            assertEquals(0, countWhere(
                    "select count(*) from wallet_account where user_id = ?", otherId));

            String cancelPath = ORDER_PATH + cancelOrderNo + "/cancel";
            String foreignBody = cancelBody("not mine");
            SignedHeaders foreignHeaders = sign(other, "POST", cancelPath, null, foreignBody);
            mockMvc.perform(signedPost(cancelPath, foreignBody, foreignHeaders))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
            assertEquals("CREATED", orderStatus(cancelOrderNo));
            assertEquals(0, transactionCount(cancelOrderNo, "UNFREEZE"));

            String firstBody = cancelBody("first cancellation");
            String secondBody = cancelBody("concurrent replay");
            SignedHeaders firstHeaders = sign(first, "POST", cancelPath, null, firstBody);
            SignedHeaders secondHeaders = sign(second, "POST", cancelPath, null, secondBody);
            ExecutorService cancellationExecutor = Executors.newFixedThreadPool(2);
            CountDownLatch cancelReady = new CountDownLatch(2);
            CountDownLatch cancelStart = new CountDownLatch(1);
            List<HttpCancelResult> cancellationResults;
            try {
                List<Future<HttpCancelResult>> futures = List.of(
                        cancellationExecutor.submit(() -> concurrentCancel(
                                cancelPath, firstBody, firstHeaders, cancelReady, cancelStart)),
                        cancellationExecutor.submit(() -> concurrentCancel(
                                cancelPath, secondBody, secondHeaders, cancelReady, cancelStart)));
                assertTrue(cancelReady.await(10, TimeUnit.SECONDS));
                cancelStart.countDown();
                cancellationResults = List.of(
                        futures.get(0).get(20, TimeUnit.SECONDS),
                        futures.get(1).get(20, TimeUnit.SECONDS));
            } finally {
                cancellationExecutor.shutdownNow();
            }
            assertEquals(List.of(200, 200), cancellationResults.stream()
                    .map(HttpCancelResult::status).sorted().toList());
            assertEquals(List.of(false, true), cancellationResults.stream()
                    .map(HttpCancelResult::replayed).sorted().toList());
            assertEquals("CANCELLED", orderStatus(cancelOrderNo));
            assertNotNull(jdbcTemplate.queryForObject(
                    "select cancelled_at from sms_order where order_no = ?",
                    LocalDateTime.class,
                    cancelOrderNo));
            assertEquals(1L, jdbcTemplate.queryForObject(
                    "select version from sms_order where order_no = ?", Long.class, cancelOrderNo));
            assertEquals(1, cancellationHistoryCount(cancelOrderNo));
            assertEquals(1, transactionCount(cancelOrderNo, "UNFREEZE"));
            assertEquals(freezeTransactionNo(cancelOrderNo), jdbcTemplate.queryForObject("""
                    select reference_transaction_no from wallet_transaction
                     where biz_no = ? and biz_type = 'UNFREEZE'
                    """, String.class, cancelOrderNo));
            assertBalances(accountId, "20.0000", "0.0000", 2L);

            SignedHeaders afterBalance = sign(second, "GET", BALANCE_PATH, "currency=CNY", "");
            mockMvc.perform(signedGet(BALANCE_PATH + "?currency=CNY", afterBalance))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.availableBalance").value("20.0000"))
                    .andExpect(jsonPath("$.data.frozenBalance").value("0.0000"))
                    .andExpect(jsonPath("$.data.totalBalance").value("20.0000"));

            String terminalOrderNo = createOrder(ownerId, skuId, "terminal", suffix);
            orderNos.add(terminalOrderNo);
            jdbcTemplate.update(
                    "update sms_order set status = 'COMPLETED' where order_no = ?",
                    terminalOrderNo);
            BusinessSnapshot terminalBefore = snapshot(terminalOrderNo, accountId);
            String terminalPath = ORDER_PATH + terminalOrderNo + "/cancel";
            String terminalBody = cancelBody("too late");
            SignedHeaders terminalHeaders = sign(first, "POST", terminalPath, null, terminalBody);
            mockMvc.perform(signedPost(terminalPath, terminalBody, terminalHeaders))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));
            assertEquals(terminalBefore, snapshot(terminalOrderNo, accountId));

            String raceOrderNo = createOrder(ownerId, skuId, "race", suffix);
            orderNos.add(raceOrderNo);
            jdbcTemplate.update(
                    "update sms_order set status = 'WAITING_MESSAGE' where order_no = ?",
                    raceOrderNo);
            String racePath = ORDER_PATH + raceOrderNo + "/cancel";
            String raceBody = cancelBody("race cancellation");
            SignedHeaders raceHeaders = sign(second, "POST", racePath, null, raceBody);
            ExecutorService raceExecutor = Executors.newFixedThreadPool(2);
            CountDownLatch raceReady = new CountDownLatch(2);
            CountDownLatch raceStart = new CountDownLatch(1);
            HttpCancelResult cancelRace;
            ServiceResult completionRace;
            Long requiredOwnerId = ownerId;
            try {
                Future<HttpCancelResult> cancelFuture = raceExecutor.submit(() -> {
                    raceReady.countDown();
                    raceStart.await();
                    return performCancel(racePath, raceBody, raceHeaders);
                });
                Future<ServiceResult> completionFuture = raceExecutor.submit(() -> {
                    raceReady.countDown();
                    raceStart.await();
                    try {
                        LocalDateTime receivedAt = LocalDateTime.now();
                        orderCompletion.complete(new OrderMessageCompletionCommand(
                                requiredOwnerId,
                                raceOrderNo,
                                receivedAt,
                                receivedAt.plusNanos(1_000_000)));
                        return new ServiceResult(true, null);
                    } catch (BusinessException exception) {
                        return new ServiceResult(false, exception.errorCode().code());
                    }
                });
                assertTrue(raceReady.await(10, TimeUnit.SECONDS));
                raceStart.countDown();
                cancelRace = cancelFuture.get(20, TimeUnit.SECONDS);
                completionRace = completionFuture.get(20, TimeUnit.SECONDS);
            } finally {
                raceExecutor.shutdownNow();
            }
            assertEquals(1, (cancelRace.status() == 200 ? 1 : 0)
                    + (completionRace.succeeded() ? 1 : 0));
            assertEquals(1, transactionCount(raceOrderNo, "UNFREEZE")
                    + transactionCount(raceOrderNo, "DEBIT"));
            assertEquals(2, countWhere(
                    "select count(*) from wallet_transaction where biz_no = ?", raceOrderNo));
            if (cancelRace.status() == 200) {
                assertEquals("CANCELLED", orderStatus(raceOrderNo));
                assertEquals("ORDER_NOT_READY_FOR_MESSAGE", completionRace.errorCode());
                assertEquals(1, transactionCount(raceOrderNo, "UNFREEZE"));
                assertBalances(accountId, "16.5679", "3.4321", 5L);
            } else {
                assertEquals(409, cancelRace.status());
                assertEquals("ORDER_NOT_CANCELLABLE", cancelRace.errorCode());
                assertTrue(completionRace.succeeded());
                assertEquals("COMPLETED", orderStatus(raceOrderNo));
                assertEquals(1, transactionCount(raceOrderNo, "DEBIT"));
                assertBalances(accountId, "13.1358", "3.4321", 5L);
            }
        } finally {
            cleanup(ownerId, otherId, clientIds, orderNos, skuCode, serviceCode, countryCode);
        }
        assertClean(ownerId, otherId, clientIds, orderNos, skuCode, serviceCode, countryCode);
    }

    private Long register(String username) {
        return registrationService.register(new RegisterUserCommand(
                username.toLowerCase(Locale.ROOT),
                "StrongPass123!",
                "MySQL P6-007 gate")).id();
    }

    private Credential credential(Long userId, String marker) {
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "MySQL P6-007 " + marker,
                60,
                null,
                "127.0.0.1",
                "mysql-p6-007-create-" + marker));
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                userId,
                created.client().clientId(),
                0,
                List.of("127.0.0.1"),
                "real database P6-007 gate",
                "127.0.0.1",
                "mysql-p6-007-whitelist-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private Long insertCatalog(String countryCode, String serviceCode, String skuCode) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'P6-007 Gate Country', 0, 'ACTIVE', 0, false, now(3), now(3))
                """, countryCode);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, 'P6-007 Gate Service', 0, 'ACTIVE', 0, false, now(3), now(3))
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
                values (?, ?, ?, 'ANY', 3.4321, 'CNY', 1200, null, 1,
                        'ACTIVE', 0, false, now(3), now(3))
                """, skuCode, countryId, serviceId);
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private Long insertWallet(Long userId) {
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 20.0000, 0.0000, 'ACTIVE', 0, now(3), now(3))
                """, userId);
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private String createOrder(Long userId, Long skuId, String marker, String suffix) {
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                userId,
                skuId,
                "MYSQL-P6-007-" + marker + "-" + suffix,
                "127.0.0.1",
                "mysql-p6-007-" + marker));
        return created.order().orderNo();
    }

    private HttpCancelResult concurrentCancel(
            String path,
            String body,
            SignedHeaders headers,
            CountDownLatch ready,
            CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        return performCancel(path, body, headers);
    }

    private HttpCancelResult performCancel(
            String path,
            String body,
            SignedHeaders headers) throws Exception {
        MvcResult result = mockMvc.perform(signedPost(path, body, headers)).andReturn();
        int status = result.getResponse().getStatus();
        String response = result.getResponse().getContentAsString();
        if (status == 200) {
            Boolean replayed = com.jayway.jsonpath.JsonPath.read(response, "$.data.replayed");
            return new HttpCancelResult(status, replayed, null);
        }
        String errorCode = com.jayway.jsonpath.JsonPath.read(response, "$.code");
        return new HttpCancelResult(status, null, errorCode);
    }

    private BusinessSnapshot snapshot(String orderNo, Long accountId) {
        return new BusinessSnapshot(
                jdbcTemplate.queryForObject(
                        "select concat(status, ':', version) from sms_order where order_no = ?",
                        String.class,
                        orderNo),
                countWhere(
                        "select count(*) from sms_order_status_log where order_no = ?", orderNo),
                countWhere(
                        "select count(*) from wallet_transaction where biz_no = ?", orderNo),
                jdbcTemplate.queryForObject(
                        "select available_balance from wallet_account where id = ?",
                        BigDecimal.class,
                        accountId),
                jdbcTemplate.queryForObject(
                        "select frozen_balance from wallet_account where id = ?",
                        BigDecimal.class,
                        accountId),
                jdbcTemplate.queryForObject(
                        "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private String orderStatus(String orderNo) {
        return jdbcTemplate.queryForObject(
                "select status from sms_order where order_no = ?", String.class, orderNo);
    }

    private int cancellationHistoryCount(String orderNo) {
        return countWhere("""
                select count(*) from sms_order_status_log
                 where order_no = ? and reason_code = 'USER_CANCELLED'
                """, orderNo);
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject("""
                select count(*) from wallet_transaction
                 where biz_no = ? and biz_type = ?
                """, Integer.class, orderNo, type);
    }

    private String freezeTransactionNo(String orderNo) {
        return jdbcTemplate.queryForObject("""
                select transaction_no from wallet_transaction
                 where biz_no = ? and biz_type = 'FREEZE'
                """, String.class, orderNo);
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
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private void cleanup(
            Long ownerId,
            Long otherId,
            List<String> clientIds,
            List<String> orderNos,
            String skuCode,
            String serviceCode,
            String countryCode) {
        for (String clientId : clientIds) {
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
        for (Long userId : new Long[]{ownerId, otherId}) {
            if (userId != null) {
                jdbcTemplate.update("""
                        delete from sms_message
                         where order_id in (select id from sms_order where user_id = ?)
                        """, userId);
                jdbcTemplate.update("""
                        delete from sms_number
                         where order_id in (select id from sms_order where user_id = ?)
                        """, userId);
                jdbcTemplate.update("""
                        delete from sms_order_provider_attempt
                         where order_id in (select id from sms_order where user_id = ?)
                        """, userId);
                jdbcTemplate.update("""
                        delete from sms_order_status_log
                         where order_id in (select id from sms_order where user_id = ?)
                        """, userId);
                jdbcTemplate.update("delete from wallet_transaction where user_id = ?", userId);
                jdbcTemplate.update("delete from sms_order where user_id = ?", userId);
                jdbcTemplate.update("delete from wallet_account where user_id = ?", userId);
            }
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
            List<String> clientIds,
            List<String> orderNos,
            String skuCode,
            String serviceCode,
            String countryCode) {
        for (String clientId : clientIds) {
            assertEquals(0, countWhere(
                    "select count(*) from api_client where client_id = ?", clientId));
            assertEquals(0, countWhere("""
                    select count(*) from biz_idempotency_record
                     where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, clientId));
        }
        for (String orderNo : orderNos) {
            assertEquals(0, countWhere(
                    "select count(*) from sms_order where order_no = ?", orderNo));
            assertEquals(0, countWhere(
                    "select count(*) from wallet_transaction where biz_no = ?", orderNo));
        }
        for (Long userId : new Long[]{ownerId, otherId}) {
            if (userId != null) {
                assertEquals(0, countWhere(
                        "select count(*) from wallet_account where user_id = ?", userId));
                assertEquals(0, countWhere(
                        "select count(*) from sys_user where id = ?", userId));
            }
        }
        if (skuCode != null) {
            assertEquals(0, countWhere(
                    "select count(*) from product_sku where sku_code = ?", skuCode));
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

    private int countWhere(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, Integer.class, argument);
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

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(String clientId, String timestamp, String nonce, String signature) {
    }

    private record HttpCancelResult(
            int status,
            Boolean replayed,
            String errorCode) {
    }

    private record ServiceResult(boolean succeeded, String errorCode) {
    }

    private record BusinessSnapshot(
            String orderState,
            int historyCount,
            int transactionCount,
            BigDecimal availableBalance,
            BigDecimal frozenBalance,
            long walletVersion) {
    }
}
