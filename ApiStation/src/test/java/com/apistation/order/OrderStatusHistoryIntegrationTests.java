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

import static org.hamcrest.Matchers.nullValue;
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
class OrderStatusHistoryIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderStatusHistoryIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void historyRequiresAuthenticationAdminRoleAndValidPagingWithoutWrites() throws Exception {
        mockMvc.perform(get("/api/orders/SO-MISSING/history"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        UserSession user = userSession("order_history_boundary");

        mockMvc.perform(get("/api/orders/SO-MISSING/history").session(user.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/orders/SO-MISSING/history")
                        .session(user.session()).param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/api/orders/SO-MISSING/history")
                        .session(user.session()).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/admin-api/orders/SO-MISSING/history").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void ownerHistoryIsIsolatedRedactedAndStablyPagedAsAForwardTimeline() throws Exception {
        UserSession owner = userSession("order_history_owner");
        UserSession other = userSession("order_history_other");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "HISTORY-OWNER-SKU");
        long orderId = insertOrder("SO-HISTORY-OWNER", owner.userId(), skuId);
        LocalDateTime sameTime = LocalDateTime.of(2026, 8, 1, 9, 0);
        insertHistory(orderId, "SO-HISTORY-OWNER", null, "CREATED",
                "ORDER_CREATED", "stored legacy text", "USER", owner.userId(),
                "created-trace", sameTime);
        insertHistory(orderId, "SO-HISTORY-OWNER", "CREATED", "ALLOCATING",
                "PROVIDER_INTERNAL", "provider raw secret", "PROVIDER", 88L,
                "provider-trace", sameTime);
        insertHistory(orderId, "SO-HISTORY-OWNER", "ALLOCATING", "CANCELLED",
                "USER_CANCELLED", "customer changed mind", "USER", owner.userId(),
                "cancel-trace", sameTime.plusSeconds(1));
        int historyBefore = count("sms_order_status_log");

        mockMvc.perform(get("/api/orders/{orderNo}/history", "SO-HISTORY-OWNER")
                        .session(other.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(get("/api/orders/{orderNo}/history", "so-history-owner")
                        .session(owner.session())
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value("SO-HISTORY-OWNER"))
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items[0].toStatus").value("CREATED"))
                .andExpect(jsonPath("$.data.items[0].reasonMessage").value("用户创建订单"))
                .andExpect(jsonPath("$.data.items[1].toStatus").value("ALLOCATING"))
                .andExpect(jsonPath("$.data.items[1].reasonCode").value("PROVIDER_INTERNAL"))
                .andExpect(jsonPath("$.data.items[1].reasonMessage").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].id").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].orderId").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].orderNo").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].operatorId").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].traceId").doesNotExist());
        mockMvc.perform(get("/api/orders/{orderNo}/history", "SO-HISTORY-OWNER")
                        .session(owner.session())
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].toStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.data.items[0].reasonMessage").value("customer changed mind"));

        assertEquals(1, count("sms_order"));
        assertEquals(historyBefore, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void adminHistoryKeepsRawReasonOperatorAndTraceForAuditWithoutWrites() throws Exception {
        UserSession owner = userSession("order_history_admin_owner");
        UserSession admin = adminSession("order_history_admin");
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "HISTORY-ADMIN-SKU");
        long orderId = insertOrder("SO-HISTORY-ADMIN", owner.userId(), skuId);
        insertHistory(orderId, "SO-HISTORY-ADMIN", "CREATED", "ALLOCATING",
                "PROVIDER_INTERNAL", "provider raw secret", "PROVIDER", 88L,
                "provider-trace", LocalDateTime.of(2026, 8, 1, 10, 0));
        int ordersBefore = count("sms_order");
        int historyBefore = count("sms_order_status_log");

        mockMvc.perform(get("/admin-api/orders/{orderNo}/history", "so-history-admin")
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value("SO-HISTORY-ADMIN"))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].fromStatus").value("CREATED"))
                .andExpect(jsonPath("$.data.items[0].toStatus").value("ALLOCATING"))
                .andExpect(jsonPath("$.data.items[0].reasonMessage").value("provider raw secret"))
                .andExpect(jsonPath("$.data.items[0].operatorType").value("PROVIDER"))
                .andExpect(jsonPath("$.data.items[0].operatorId").value(88))
                .andExpect(jsonPath("$.data.items[0].traceId").value("provider-trace"))
                .andExpect(jsonPath("$.data.items[0].id").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].orderId").doesNotExist());
        mockMvc.perform(get("/admin-api/orders/SO-MISSING/history").session(admin.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        assertEquals(ordersBefore, count("sms_order"));
        assertEquals(historyBefore, count("sms_order_status_log"));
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

    private long insertOrder(String orderNo, Long userId, long skuId) {
        LocalDateTime createdAt = LocalDateTime.now().minusMinutes(1);
        jdbcTemplate.update("""
                insert into sms_order (
                    order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, currency, status,
                    idempotency_key, expires_at, version, created_at, updated_at)
                values (?, ?, ?, 'CN', 'TELEGRAM', 'Telegram', 6.7890, 'CNY', 'CANCELLED',
                    ?, ?, 2, ?, ?)
                """,
                orderNo,
                userId,
                skuId,
                "history-" + orderNo,
                createdAt.plusMinutes(20),
                createdAt,
                createdAt);
        return jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
    }

    private void insertHistory(
            long orderId,
            String orderNo,
            String fromStatus,
            String toStatus,
            String reasonCode,
            String reasonMessage,
            String operatorType,
            Long operatorId,
            String traceId,
            LocalDateTime createdAt) {
        jdbcTemplate.update("""
                insert into sms_order_status_log (
                    order_id, order_no, from_status, to_status, reason_code, reason_message,
                    operator_type, operator_id, trace_id, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                orderId,
                orderNo,
                fromStatus,
                toStatus,
                reasonCode,
                reasonMessage,
                operatorType,
                operatorId,
                traceId,
                createdAt);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private record UserSession(Long userId, MockHttpSession session) {
    }

    private record MasterData(Long countryId, Long serviceId) {
    }
}
