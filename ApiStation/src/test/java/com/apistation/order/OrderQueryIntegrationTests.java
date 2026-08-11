package com.apistation.order;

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

import java.time.LocalDateTime;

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
class OrderQueryIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderQueryIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void queryRequiresAuthenticationAndRejectsInvalidBoundariesWithoutWrites() throws Exception {
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        UserSession user = userSession("order_query_boundary_user");

        mockMvc.perform(get("/api/orders").session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.items").isEmpty());
        mockMvc.perform(get("/api/orders").session(user.session()).param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/api/orders").session(user.session()).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/api/orders").session(user.session()).param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_INVALID_QUERY"));
        mockMvc.perform(get("/api/orders")
                        .session(user.session())
                        .param("createdFrom", "2026-08-02T00:00:00")
                        .param("createdTo", "2026-08-01T00:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_INVALID_QUERY"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void usersAreIsolatedAndQueryDtoOmitsInternalAndSensitiveFields() throws Exception {
        UserSession first = userSession("order_query_owner_one");
        UserSession second = userSession("order_query_owner_two");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "QUERY-SKU-OWNER");
        long orderId = insertOrder(
                "SO-OWNER-TWO", second.userId(), skuId, "Owner Two Telegram",
                "CREATED", "owner-two-idem", LocalDateTime.now().minusMinutes(1));
        insertStatusLog(orderId, "SO-OWNER-TWO", second.userId());
        int ordersBefore = count("sms_order");
        int historyBefore = count("sms_order_status_log");

        mockMvc.perform(get("/api/orders/{orderNo}", "SO-OWNER-TWO")
                        .session(first.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/orders").session(first.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        mockMvc.perform(get("/api/orders/{orderNo}", "so-owner-two")
                        .session(second.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value("SO-OWNER-TWO"))
                .andExpect(jsonPath("$.data.userId").value(second.userId()))
                .andExpect(jsonPath("$.data.salePrice").value(6.7890))
                .andExpect(jsonPath("$.data.id").doesNotExist())
                .andExpect(jsonPath("$.data.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.data.providerCost").doesNotExist())
                .andExpect(jsonPath("$.data.currentProviderId").doesNotExist())
                .andExpect(jsonPath("$.data.failureCode").doesNotExist())
                .andExpect(jsonPath("$.data.failureMessage").doesNotExist())
                .andExpect(jsonPath("$.data.clientIp").doesNotExist());
        mockMvc.perform(get("/api/orders")
                        .session(second.session())
                        .param("skuId", Long.toString(skuId))
                        .param("status", "created")
                        .param("keyword", "owner two"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-OWNER-TWO"));

        assertEquals(ordersBefore, count("sms_order"));
        assertEquals(historyBefore, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void completedOrderRemainsInCustomerListWhileExpiredDetailStaysHidden() throws Exception {
        UserSession owner = userSession("order_query_expired_owner");
        UserSession admin = adminSession("order_query_expired_admin");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "QUERY-SKU-EXPIRED");
        insertOrder(
                "SO-CUSTOMER-HIDDEN",
                owner.userId(),
                skuId,
                "Expired Customer Order",
                "COMPLETED",
                "expired-customer-idem",
                LocalDateTime.now().minusMinutes(21));

        mockMvc.perform(get("/api/orders/{orderNo}", "SO-CUSTOMER-HIDDEN")
                        .session(owner.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/orders").session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-CUSTOMER-HIDDEN"))
                .andExpect(jsonPath("$.data.items[0].skuName").value("Expired Customer Order"));
        mockMvc.perform(get("/admin-api/orders/{orderNo}", "SO-CUSTOMER-HIDDEN")
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value("SO-CUSTOMER-HIDDEN"));
        assertEquals(1, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
    }

    @Test
    void onlyAdminCanQueryAllWithCombinedFiltersLiteralKeywordAndStablePaging() throws Exception {
        UserSession first = userSession("order_query_filter_one");
        UserSession second = userSession("order_query_filter_two");
        UserSession admin = adminSession("order_query_admin");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "QUERY-SKU-FILTER");
        insertOrder(
                "SO-FILTER-A", first.userId(), skuId, "Legacy Order",
                "CREATED", "filter-a", LocalDateTime.of(2026, 7, 31, 10, 0));
        LocalDateTime sameTime = LocalDateTime.of(2026, 8, 1, 10, 0);
        insertOrder(
                "SO-FILTER-B", second.userId(), skuId, "Telegram Premium",
                "COMPLETED", "filter-b", sameTime);
        insertOrder(
                "SO-FILTER-C", second.userId(), skuId, "Telegram Promo%_Literal",
                "COMPLETED", "filter-c", sameTime);

        mockMvc.perform(get("/admin-api/orders").session(first.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));

        mockMvc.perform(get("/admin-api/orders")
                        .session(admin.session())
                        .param("userId", second.userId().toString())
                        .param("skuId", Long.toString(skuId))
                        .param("status", "completed")
                        .param("keyword", "telegram")
                        .param("createdFrom", "2026-08-01T00:00:00")
                        .param("createdTo", "2026-08-02T00:00:00")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-FILTER-C"));
        mockMvc.perform(get("/admin-api/orders")
                        .session(admin.session())
                        .param("userId", second.userId().toString())
                        .param("status", "COMPLETED")
                        .param("keyword", "telegram")
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-FILTER-B"));
        mockMvc.perform(get("/admin-api/orders")
                        .session(admin.session())
                        .param("orderNo", "so-filter-b"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-FILTER-B"));
        mockMvc.perform(get("/admin-api/orders")
                        .session(admin.session())
                        .param("keyword", "%_"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].orderNo").value("SO-FILTER-C"));
        mockMvc.perform(get("/admin-api/orders")
                        .session(admin.session())
                        .param("createdTo", "2026-07-31T10:00:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/admin-api/orders/{orderNo}", "so-filter-c")
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(second.userId()))
                .andExpect(jsonPath("$.data.orderNo").value("SO-FILTER-C"));

        assertEquals(3, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
        return new UserSession(userId, loginSession(username));
    }

    private UserSession adminSession(String username) throws Exception {
        long userId = register(username);
        grantAdminRole(username);
        return new UserSession(userId, loginSession(username));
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

    private void grantAdminRole(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp
                from sys_user u
                join sys_role r on r.role_code = 'ADMIN'
                where u.username = ?
                """, username));
    }

    private MasterData insertMasterData() {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', '中国', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('TELEGRAM', 'Telegram', 'Telegram', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """);
        return new MasterData(
                jdbcTemplate.queryForObject(
                        "select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject(
                        "select id from product_service where service_code = 'TELEGRAM'", Long.class));
    }

    private long insertSku(MasterData master, String skuCode) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 6.7890, 'CNY', 1200, null, 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, master.countryId(), master.serviceId());
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private long insertOrder(
            String orderNo,
            Long userId,
            long skuId,
            String skuName,
            String status,
            String idempotencyKey,
            LocalDateTime createdAt) {
        jdbcTemplate.update("""
                insert into sms_order (
                    order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, provider_cost,
                    currency, status, idempotency_key, current_provider_id, failure_code,
                    failure_message, client_ip, expires_at, version, created_at, updated_at)
                values (?, ?, ?, 'CN', 'TELEGRAM', ?, 6.7890, 0.1234, 'CNY', ?, ?, 987,
                    'PROVIDER_INTERNAL', 'secret provider failure', '10.0.0.8', ?, 3, ?, ?)
                """,
                orderNo,
                userId,
                skuId,
                skuName,
                status,
                idempotencyKey,
                createdAt.plusMinutes(20),
                createdAt,
                createdAt);
        return jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
    }

    private void insertStatusLog(long orderId, String orderNo, Long userId) {
        jdbcTemplate.update("""
                insert into sms_order_status_log (
                    order_id, order_no, from_status, to_status, reason_code, reason_message,
                    operator_type, operator_id, trace_id, created_at)
                values (?, ?, null, 'CREATED', 'ORDER_CREATED', 'created', 'USER', ?,
                    'query-read-only-check', current_timestamp)
                """, orderId, orderNo, userId);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private record UserSession(Long userId, MockHttpSession session) {
    }

    private record MasterData(Long countryId, Long serviceId) {
    }
}
