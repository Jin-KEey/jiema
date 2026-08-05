package com.apistation.order;

import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/order-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/order-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/order-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class OrderCreationIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final OrderCreationService orderCreationService;

    @Autowired
    OrderCreationIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            OrderCreationService orderCreationService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.orderCreationService = orderCreationService;
    }

    @Test
    void createRequiresAuthenticationCsrfAndValidBody() throws Exception {
        UserSession user = userSession("order_security_user");

        mockMvc.perform(post("/api/orders")
                        .session(user.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody(1L, "without-csrf")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        postOrder(user, 0L, "invalid-sku")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        postOrder(user, 999L, "missing-sku")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_PRODUCT_UNAVAILABLE"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
    }

    @Test
    void createPersistsSnapshotHistoryAndFreezeInOneTransaction() throws Exception {
        UserSession user = userSession("order_exact_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-EXACT", "12.3456", "ACTIVE", 3);
        long accountId = insertWallet(user.userId(), "20.0000", "ACTIVE");

        MvcResult result = postOrder(user, skuId, "order-exact-idem", "order-create-trace")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.productSkuId").value(skuId))
                .andExpect(jsonPath("$.data.countryCode").value("CN"))
                .andExpect(jsonPath("$.data.serviceCode").value("TELEGRAM"))
                .andExpect(jsonPath("$.data.skuName").value("Telegram"))
                .andExpect(jsonPath("$.data.salePrice").value(12.3456))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andReturn();
        String orderNo = JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderNo");

        assertEquals("CN", stringValue("select country_code_snapshot from sms_order where order_no = ?", orderNo));
        assertEquals("TELEGRAM", stringValue("select service_code_snapshot from sms_order where order_no = ?", orderNo));
        assertEquals("Telegram", stringValue("select sku_name_snapshot from sms_order where order_no = ?", orderNo));
        assertEquals(new BigDecimal("12.3456"), jdbcTemplate.queryForObject(
                "select sale_price from sms_order where order_no = ?", BigDecimal.class, orderNo));
        assertEquals("CREATED", stringValue("select to_status from sms_order_status_log where order_no = ?", orderNo));
        assertEquals("ORDER_CREATED", stringValue("select reason_code from sms_order_status_log where order_no = ?", orderNo));
        assertEquals("USER", stringValue("select operator_type from sms_order_status_log where order_no = ?", orderNo));
        assertEquals("order-create-trace", stringValue("select trace_id from sms_order_status_log where order_no = ?", orderNo));
        assertEquals(new BigDecimal("7.6544"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(new BigDecimal("12.3456"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
        assertEquals("FREEZE", stringValue(
                "select biz_type from wallet_transaction where biz_no = ?", orderNo));
        assertEquals("ORDER:FREEZE:" + orderNo, stringValue(
                "select idempotency_key from wallet_transaction where biz_no = ?", orderNo));
    }

    @Test
    void exactReplayReturnsOriginalWhileDifferentSkuWithSameKeyConflicts() throws Exception {
        UserSession user = userSession("order_idempotent_user");
        MasterData master = insertMasterData();
        long firstSku = insertSku(master, "SKU-IDEM-ONE", "1.0000", "ACTIVE", null);
        long secondSku = insertSku(master, "SKU-IDEM-TWO", "2.0000", "ACTIVE", null);
        insertWallet(user.userId(), "10.0000", "ACTIVE");

        MvcResult created = postOrder(user, firstSku, "same-order-key")
                .andExpect(status().isCreated())
                .andReturn();
        String orderNo = JsonPath.read(created.getResponse().getContentAsString(), "$.data.orderNo");
        postOrder(user, firstSku, "same-order-key")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(orderNo));
        postOrder(user, secondSku, "same-order-key")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_IDEMPOTENCY_CONFLICT"));

        assertEquals(1, count("sms_order"));
        assertEquals(1, count("sms_order_status_log"));
        assertEquals(1, count("wallet_transaction"));
    }

    @Test
    void inactiveCatalogDimensionsAreNeverSellable() throws Exception {
        UserSession user = userSession("order_catalog_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-INACTIVE", "1.0000", "INACTIVE", null);
        insertWallet(user.userId(), "10.0000", "ACTIVE");

        postOrder(user, skuId, "inactive-sku")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_PRODUCT_UNAVAILABLE"));
        jdbcTemplate.update("update product_sku set status = 'ACTIVE' where id = ?", skuId);
        jdbcTemplate.update("update product_country set status = 'INACTIVE' where id = ?", master.countryId());
        postOrder(user, skuId, "inactive-country")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_PRODUCT_UNAVAILABLE"));
        jdbcTemplate.update("update product_country set status = 'ACTIVE' where id = ?", master.countryId());
        jdbcTemplate.update("update product_service set status = 'INACTIVE' where id = ?", master.serviceId());
        postOrder(user, skuId, "inactive-service")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_PRODUCT_UNAVAILABLE"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void walletMustExistBeActiveAndCoverExactSalePrice() throws Exception {
        UserSession user = userSession("order_wallet_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-WALLET", "5.0000", "ACTIVE", null);

        postOrder(user, skuId, "missing-wallet")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_WALLET_UNAVAILABLE"));
        long accountId = insertWallet(user.userId(), "10.0000", "FROZEN");
        postOrder(user, skuId, "frozen-wallet")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_WALLET_UNAVAILABLE"));
        jdbcTemplate.update(
                "update wallet_account set status = 'ACTIVE', available_balance = 4.9999 where id = ?",
                accountId);
        postOrder(user, skuId, "insufficient-wallet")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_INSUFFICIENT_BALANCE"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void dailyLimitCountsAllOrdersCreatedDuringShanghaiBusinessDay() throws Exception {
        UserSession user = userSession("order_daily_limit_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-LIMIT", "1.0000", "ACTIVE", 1);
        insertWallet(user.userId(), "10.0000", "ACTIVE");

        postOrder(user, skuId, "daily-first")
                .andExpect(status().isCreated());
        postOrder(user, skuId, "daily-second")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_DAILY_LIMIT_EXCEEDED"));

        assertEquals(1, count("sms_order"));
        assertEquals(1, count("wallet_transaction"));
    }

    @Test
    void concurrentIdenticalRequestsCreateOneOrderAndOneHistoryEntry() throws Exception {
        UserSession user = userSession("order_concurrent_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-CONCURRENT", "3.0000", "ACTIVE", 5);
        insertWallet(user.userId(), "10.0000", "ACTIVE");
        CreateOrderCommand command = new CreateOrderCommand(
                user.userId(), skuId, "concurrent-order-key", "127.0.0.1", "concurrent-trace");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<CreateOrderResult>> futures = List.of(
                    executor.submit(() -> concurrentCreate(command, ready, start)),
                    executor.submit(() -> concurrentCreate(command, ready, start)));
            ready.await();
            start.countDown();
            CreateOrderResult first = futures.get(0).get();
            CreateOrderResult second = futures.get(1).get();

            assertEquals(first.order().orderNo(), second.order().orderNo());
            assertEquals(1, (first.created() ? 1 : 0) + (second.created() ? 1 : 0));
            assertEquals(1, count("sms_order"));
            assertEquals(1, count("sms_order_status_log"));
            assertEquals(1, count("wallet_transaction"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void statusHistoryFailureRollsBackTheOrder() throws Exception {
        UserSession user = userSession("order_rollback_user");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-ROLLBACK", "1.0000", "ACTIVE", null);
        insertWallet(user.userId(), "10.0000", "ACTIVE");
        jdbcTemplate.execute("drop table sms_order_status_log");

        postOrder(user, skuId, "rollback-order")
                .andExpect(status().is5xxServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("wallet_transaction"));
    }

    private CreateOrderResult concurrentCreate(
            CreateOrderCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return orderCreationService.create(command);
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
        MockHttpSession session = loginSession(username);
        return new UserSession(userId, session, csrfToken(session));
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return userId.longValue();
    }

    private MockHttpSession loginSession(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private String csrfToken(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private MasterData insertMasterData() {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', '中国', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted, created_at, updated_at)
                values ('TELEGRAM', 'Telegram', 'Telegram', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        return new MasterData(
                jdbcTemplate.queryForObject(
                        "select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject(
                        "select id from product_service where service_code = 'TELEGRAM'", Long.class));
    }

    private long insertSku(
            MasterData master,
            String skuCode,
            String price,
            String status,
            Integer dailyLimit) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', ?, 'CNY', 1200, ?, 0, ?, 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, master.countryId(), master.serviceId(), new BigDecimal(price), dailyLimit, status);
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private long insertWallet(Long userId, String availableBalance, String status) {
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', ?, 0.0000, ?, 0, current_timestamp, current_timestamp)
                """, userId, new BigDecimal(availableBalance), status);
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private ResultActions postOrder(UserSession user, long skuId, String idempotencyKey) throws Exception {
        return postOrder(user, skuId, idempotencyKey, "order-test-request");
    }

    private ResultActions postOrder(
            UserSession user,
            long skuId,
            String idempotencyKey,
            String requestId) throws Exception {
        return mockMvc.perform(post("/api/orders")
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderBody(skuId, idempotencyKey)));
    }

    private String stringValue(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, String.class, argument);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private static String orderBody(long skuId, String idempotencyKey) {
        return """
                {"skuId":%d,"idempotencyKey":"%s"}
                """.formatted(skuId, idempotencyKey);
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record MasterData(Long countryId, Long serviceId) {
    }
}
