package com.apistation.integration;

import com.apistation.common.api.error.BusinessException;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
class ProductWalletOrderIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final CountryManagementService countryManagementService;
    private final ServiceManagementService serviceManagementService;
    private final SkuManagementService skuManagementService;
    private final OrderCreationService orderCreationService;

    @Autowired
    ProductWalletOrderIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            CountryManagementService countryManagementService,
            ServiceManagementService serviceManagementService,
            SkuManagementService skuManagementService,
            OrderCreationService orderCreationService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.countryManagementService = countryManagementService;
        this.serviceManagementService = serviceManagementService;
        this.skuManagementService = skuManagementService;
        this.orderCreationService = orderCreationService;
    }

    @Test
    void websiteLifecycleIsIdempotentIsolatedAuditableAndReadOnlyOnGets() throws Exception {
        UserSession admin = adminSession("p2_flow_admin");
        UserSession owner = userSession("p2_flow_owner");
        UserSession intruder = userSession("p2_flow_intruder");
        SkuItem sku = createSku(admin.userId(), "FLOW", "3.5000");

        long accountId = accountId(openWallet(owner, "CNY")
                .andExpect(status().isCreated())
                .andReturn());
        openWallet(owner, "cny")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(accountId));

        MvcResult rechargeCreated = postRecharge(
                owner, "cny", "10.0000", "p2-flow-recharge")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andReturn();
        String rechargeNo = JsonPath.read(
                rechargeCreated.getResponse().getContentAsString(), "$.data.rechargeNo");
        postRecharge(owner, "CNY", "10.0000", "p2-flow-recharge")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rechargeNo").value(rechargeNo));

        MvcResult orderCreated = postOrder(owner, sku.id(), "p2-flow-order", "p2-flow-order-create")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andReturn();
        String orderNo = JsonPath.read(
                orderCreated.getResponse().getContentAsString(), "$.data.orderNo");
        postOrder(owner, sku.id(), "p2-flow-order", "p2-flow-order-replay")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(orderNo));

        DbSnapshot beforeRejectedAccess = snapshot(accountId);
        mockMvc.perform(get("/api/orders/{orderNo}", orderNo).session(intruder.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/orders/{orderNo}/history", orderNo).session(intruder.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/admin-api/orders/{orderNo}", orderNo).session(owner.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        postCancel(intruder, orderNo, 0, "not mine", "p2-flow-intruder-cancel")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        assertEquals(beforeRejectedAccess, snapshot(accountId));

        DbSnapshot beforeReads = snapshot(accountId);
        mockMvc.perform(get("/api/orders/{orderNo}", orderNo).session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(orderNo))
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andExpect(jsonPath("$.data.id").doesNotExist())
                .andExpect(jsonPath("$.data.idempotencyKey").doesNotExist());
        mockMvc.perform(get("/api/orders")
                        .session(owner.session())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].orderNo").value(orderNo));
        mockMvc.perform(get("/api/orders/{orderNo}/history", orderNo)
                        .session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].reasonCode").value("ORDER_CREATED"))
                .andExpect(jsonPath("$.data.items[0].reasonMessage").value("用户创建订单"))
                .andExpect(jsonPath("$.data.items[0].operatorId").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].traceId").doesNotExist());
        mockMvc.perform(get("/admin-api/orders/{orderNo}", orderNo).session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(orderNo));
        mockMvc.perform(get("/admin-api/orders/{orderNo}/history", orderNo)
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].operatorId").value(owner.userId()))
                .andExpect(jsonPath("$.data.items[0].traceId").value("p2-flow-order-create"));
        assertEquals(beforeReads, snapshot(accountId));

        postCancel(owner, orderNo, 0, "No longer needed", "p2-flow-cancel")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.version").value(1));
        postCancel(owner, orderNo, 0, "replay must not overwrite", "p2-flow-cancel-replay")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.version").value(1));

        mockMvc.perform(get("/api/orders/{orderNo}/history", orderNo).session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].reasonCode").value("ORDER_CREATED"))
                .andExpect(jsonPath("$.data.items[1].reasonCode").value("USER_CANCELLED"))
                .andExpect(jsonPath("$.data.items[1].reasonMessage").value("No longer needed"));

        assertEquals(1, count("wallet_recharge_order"));
        assertEquals(1, count("sms_order"));
        assertEquals(2, countWhere("sms_order_status_log", "order_no", orderNo));
        assertEquals(1, transactionCount(orderNo, "FREEZE"));
        assertEquals(1, transactionCount(orderNo, "UNFREEZE"));
        assertEquals(0, transactionCount(orderNo, "DEBIT"));
        assertBalance(accountId, "10.0000", "0.0000", 3L);
    }

    @Test
    void orderAndHistoryPagingStayStableWhenTimestampsTie() throws Exception {
        UserSession owner = userSession("p2_sort_owner");
        SkuItem sku = createSku(owner.userId(), "SORT", "2.0000");
        long accountId = accountId(openWallet(owner, "CNY").andExpect(status().isCreated()).andReturn());
        postRecharge(owner, "CNY", "20.0000", "p2-sort-recharge")
                .andExpect(status().isCreated());

        String firstOrderNo = orderNo(postOrder(
                owner, sku.id(), "p2-sort-order-1", "p2-sort-create-1")
                .andExpect(status().isCreated()).andReturn());
        String secondOrderNo = orderNo(postOrder(
                owner, sku.id(), "p2-sort-order-2", "p2-sort-create-2")
                .andExpect(status().isCreated()).andReturn());
        postCancel(owner, firstOrderNo, 0, "sort cancellation", "p2-sort-cancel")
                .andExpect(status().isOk());

        long firstOrderId = longValue("select id from sms_order where order_no = ?", firstOrderNo);
        long secondOrderId = longValue("select id from sms_order where order_no = ?", secondOrderNo);
        LocalDateTime tiedAt = LocalDateTime.now().minusMinutes(1).withNano(0);
        assertEquals(2, jdbcTemplate.update(
                "update sms_order set created_at = ?, updated_at = ? where order_no in (?, ?)",
                tiedAt, tiedAt, firstOrderNo, secondOrderNo));
        assertEquals(2, jdbcTemplate.update(
                "update sms_order_status_log set created_at = ? where order_no = ?",
                tiedAt, firstOrderNo));

        String newestById = firstOrderId > secondOrderId ? firstOrderNo : secondOrderNo;
        String olderById = firstOrderId > secondOrderId ? secondOrderNo : firstOrderNo;
        DbSnapshot beforeReads = snapshot(accountId);
        mockMvc.perform(get("/api/orders")
                        .session(owner.session())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value(newestById));
        mockMvc.perform(get("/api/orders")
                        .session(owner.session())
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value(olderById));
        mockMvc.perform(get("/api/orders/{orderNo}/history", firstOrderNo)
                        .session(owner.session())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].reasonCode").value("ORDER_CREATED"));
        mockMvc.perform(get("/api/orders/{orderNo}/history", firstOrderNo)
                        .session(owner.session())
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].reasonCode").value("USER_CANCELLED"));
        assertEquals(beforeReads, snapshot(accountId));
    }

    @Test
    void concurrentOrdersAfterRechargeNeverOverdrawTheWallet() throws Exception {
        UserSession owner = userSession("p2_concurrent_owner");
        SkuItem sku = createSku(owner.userId(), "RACE", "4.0000");
        long accountId = accountId(openWallet(owner, "CNY").andExpect(status().isCreated()).andReturn());
        postRecharge(owner, "CNY", "5.0000", "p2-race-recharge")
                .andExpect(status().isCreated());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<OrderAttempt> attempts;
        try {
            Future<OrderAttempt> first = executor.submit(() -> createAfterBarrier(
                    new CreateOrderCommand(
                            owner.userId(), sku.id(), "p2-race-order-1",
                            "127.0.0.1", "p2-race-create-1"),
                    ready,
                    start));
            Future<OrderAttempt> second = executor.submit(() -> createAfterBarrier(
                    new CreateOrderCommand(
                            owner.userId(), sku.id(), "p2-race-order-2",
                            "127.0.0.1", "p2-race-create-2"),
                    ready,
                    start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            attempts = List.of(
                    first.get(20, TimeUnit.SECONDS),
                    second.get(20, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, attempts.stream().filter(OrderAttempt::succeeded).count());
        assertEquals(1, attempts.stream()
                .filter(attempt -> "ORDER_INSUFFICIENT_BALANCE".equals(attempt.errorCode()))
                .count());
        assertEquals(1, count("sms_order"));
        assertEquals(1, count("sms_order_status_log"));
        assertEquals(1, count("wallet_recharge_order"));
        assertEquals(2, count("wallet_transaction"));
        assertBalance(accountId, "1.0000", "4.0000", 2L);
    }

    @Test
    void orderHistoryFailureRollsBackOrderAndFreezeAfterARealRecharge() throws Exception {
        UserSession owner = userSession("p2_rollback_owner");
        SkuItem sku = createSku(owner.userId(), "BACK", "3.0000");
        long accountId = accountId(openWallet(owner, "CNY").andExpect(status().isCreated()).andReturn());
        postRecharge(owner, "CNY", "7.0000", "p2-rollback-recharge")
                .andExpect(status().isCreated());
        jdbcTemplate.execute("drop table sms_order_status_log");

        postOrder(owner, sku.id(), "p2-rollback-order", "p2-rollback-create")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, count("sms_order"));
        assertEquals(1, count("wallet_recharge_order"));
        assertEquals(1, count("wallet_transaction"));
        assertEquals("RECHARGE", jdbcTemplate.queryForObject(
                "select biz_type from wallet_transaction", String.class));
        assertBalance(accountId, "7.0000", "0.0000", 1L);
    }

    private OrderAttempt createAfterBarrier(
            CreateOrderCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            CreateOrderResult result = orderCreationService.create(command);
            return new OrderAttempt(true, result.order().orderNo(), null);
        } catch (BusinessException exception) {
            return new OrderAttempt(false, null, exception.errorCode().code());
        }
    }

    private SkuItem createSku(Long operatorId, String prefix, String price) {
        CountryItem country = countryManagementService.create(new CreateCountryCommand(
                prefix + "C",
                "+99",
                prefix + "测试国家",
                prefix + " Test Country",
                null,
                0,
                CountryStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "p2-012-country-" + prefix.toLowerCase()));
        ServiceItem service = serviceManagementService.create(new CreateServiceCommand(
                prefix + "_SVC",
                prefix + "测试服务",
                prefix + " Test",
                "P2-012 integration service",
                null,
                0,
                ServiceStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "p2-012-service-" + prefix.toLowerCase()));
        return skuManagementService.create(new CreateSkuCommand(
                prefix + "_SKU",
                country.id(),
                service.id(),
                "ANY",
                new BigDecimal(price),
                "CNY",
                1200,
                10,
                0,
                SkuStatus.ACTIVE,
                operatorId,
                "127.0.0.1",
                "p2-012-sku-" + prefix.toLowerCase()));
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
        MockHttpSession session = loginSession(username);
        return new UserSession(userId, session, csrfToken(session));
    }

    private UserSession adminSession(String username) throws Exception {
        long userId = register(username);
        grantAdminRole(username);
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
        return ((Number) JsonPath.read(
                result.getResponse().getContentAsString(), "$.data.id")).longValue();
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

    private void grantAdminRole(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp from sys_user u
                join sys_role r on r.role_code = 'ADMIN' where u.username = ?
                """, username));
    }

    private ResultActions openWallet(UserSession user, String currency) throws Exception {
        return mockMvc.perform(post("/api/wallet/accounts")
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"%s"}
                        """.formatted(currency)));
    }

    private ResultActions postRecharge(
            UserSession user,
            String currency,
            String amount,
            String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/wallet/recharges")
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"%s","amount":%s,"idempotencyKey":"%s"}
                        """.formatted(currency, amount, idempotencyKey)));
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
                .content("""
                        {"skuId":%d,"idempotencyKey":"%s"}
                        """.formatted(skuId, idempotencyKey)));
    }

    private ResultActions postCancel(
            UserSession user,
            String orderNo,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(post("/api/orders/{orderNo}/cancel", orderNo)
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"version":%d,"reason":"%s"}
                        """.formatted(version, reason)));
    }

    private long accountId(MvcResult result) throws Exception {
        return ((Number) JsonPath.read(
                result.getResponse().getContentAsString(), "$.data.id")).longValue();
    }

    private String orderNo(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.orderNo");
    }

    private DbSnapshot snapshot(long accountId) {
        return new DbSnapshot(
                count("wallet_recharge_order"),
                count("sms_order"),
                count("sms_order_status_log"),
                count("wallet_transaction"),
                decimalValue("select available_balance from wallet_account where id = ?", accountId),
                decimalValue("select frozen_balance from wallet_account where id = ?", accountId),
                longValue("select version from wallet_account where id = ?", accountId));
    }

    private void assertBalance(
            long accountId,
            String available,
            String frozen,
            long version) {
        assertEquals(new BigDecimal(available), decimalValue(
                "select available_balance from wallet_account where id = ?", accountId));
        assertEquals(new BigDecimal(frozen), decimalValue(
                "select frozen_balance from wallet_account where id = ?", accountId));
        assertEquals(version, longValue(
                "select version from wallet_account where id = ?", accountId));
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = ?",
                Integer.class,
                orderNo,
                type);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private int countWhere(String table, String column, Object value) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ?",
                Integer.class,
                value);
    }

    private BigDecimal decimalValue(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, BigDecimal.class, argument);
    }

    private long longValue(String sql, Object argument) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, argument);
        assertNotNull(value);
        return value;
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record OrderAttempt(boolean succeeded, String orderNo, String errorCode) {
    }

    private record DbSnapshot(
            int rechargeOrders,
            int orders,
            int histories,
            int transactions,
            BigDecimal available,
            BigDecimal frozen,
            long accountVersion) {
    }
}
