package com.apistation.product;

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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {"/sql/auth-registration-schema.sql", "/sql/product-country-schema.sql"},
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ServiceManagementIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    ServiceManagementIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void activeServiceListRequiresLoginAndAdminEndpointsRequireAdminRole() throws Exception {
        mockMvc.perform(get("/api/services"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        register("service_normal_user");
        MockHttpSession normalSession = loginSession("service_normal_user");
        insertService("TELEGRAM", "Telegram", "ACTIVE", 1);
        insertService("WHATSAPP", "WhatsApp", "INACTIVE", 2);

        mockMvc.perform(get("/api/services").session(normalSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].serviceCode").value("TELEGRAM"));
        mockMvc.perform(get("/admin-api/services").session(normalSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void adminCreatesNormalizedServiceAndWritesControlledAudit() throws Exception {
        AdminSession admin = adminSession("service_create_admin");

        MvcResult result = createService(
                admin,
                "telegram",
                "Telegram",
                "Telegram Platform",
                "接收 Telegram 验证码",
                10,
                "ACTIVE",
                "service-create-001")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.serviceCode").value("TELEGRAM"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Number serviceId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");

        assertEquals("TELEGRAM", jdbcTemplate.queryForObject(
                "select service_code from product_service where id = ?",
                String.class,
                serviceId.longValue()));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "SERVICE_CREATE")
                        .param("targetId", serviceId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].module").value("PRODUCT"))
                .andExpect(jsonPath("$.data.items[0].targetType").value("SERVICE"))
                .andExpect(jsonPath("$.data.items[0].detail.serviceCode").value("TELEGRAM"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("service-create-001"));
    }

    @Test
    void serviceWritesRequireCsrfAndValidationAndUniqueCodeAreStable() throws Exception {
        AdminSession admin = adminSession("service_validation_admin");

        mockMvc.perform(post("/admin-api/services")
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(serviceJson("TELEGRAM", "Telegram", "Telegram", "验证码", 0, "ACTIVE")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(post("/admin-api/services")
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(serviceJson("?", "", "Telegram", "验证码", -1, "ACTIVE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));

        createService(admin, "telegram", "Telegram", "Telegram", "验证码", 0,
                "ACTIVE", "service-unique-1")
                .andExpect(status().isCreated());
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = 'TELEGRAM'",
                Long.class);
        mockMvc.perform(put("/admin-api/services/{serviceId}", serviceId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "serviceCode": "TELEGRAM",
                                  "serviceName": "Telegram",
                                  "platformName": "Telegram",
                                  "sortNo": 0,
                                  "reason": "漏传版本"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        createService(admin, "TELEGRAM", "Telegram 2", "Telegram", "重复", 1,
                "ACTIVE", "service-unique-2")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_CODE_ALREADY_EXISTS"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from product_service where service_code = 'TELEGRAM'",
                Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_operation_log where operation = 'SERVICE_CREATE' and result = 'FAILED'",
                Integer.class));
    }

    @Test
    void adminUpdatesServiceWithVersionAndStaleVersionIsRejected() throws Exception {
        AdminSession admin = adminSession("service_update_admin");
        long serviceId = createdServiceId(admin, "WHATSAPP", "WhatsApp", "Meta", "初始描述", 3);

        updateService(admin, serviceId, "whatsapp", "WhatsApp OTP", "Meta", "更新描述", 4, 0,
                "修正名称 password=hidden", "service-update-001")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.serviceCode").value("WHATSAPP"))
                .andExpect(jsonPath("$.data.serviceName").value("WhatsApp OTP"))
                .andExpect(jsonPath("$.data.version").value(1));
        updateService(admin, serviceId, "WHATSAPP", "WhatsApp stale", "Meta", "旧描述", 5, 0,
                "旧版本更新", "service-update-stale")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_STATE_CONFLICT"));

        assertEquals("WhatsApp OTP", jdbcTemplate.queryForObject(
                "select service_name from product_service where id = ?",
                String.class,
                serviceId));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "SERVICE_UPDATE")
                        .param("targetId", Long.toString(serviceId))
                        .param("result", "SUCCESS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].detail.changedFields")
                        .value("serviceName,description,sortNo"))
                .andExpect(jsonPath("$.data.items[0].detail.reason")
                        .value("修正名称 password=[REDACTED]"))
                .andExpect(content().string(not(containsString("hidden"))));
    }

    @Test
    void statusChangeControlsWebsiteVisibilityAndRejectsNoOpTransition() throws Exception {
        AdminSession admin = adminSession("service_status_admin");
        long serviceId = createdServiceId(admin, "SIGNAL", "Signal", "Signal", "Signal OTP", 2);

        changeStatus(admin, serviceId, "INACTIVE", 0, "暂停售卖", "service-status-off")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        mockMvc.perform(get("/api/services").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        changeStatus(admin, serviceId, "INACTIVE", 1, "重复停用", "service-status-repeat")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_SERVICE_STATUS_TRANSITION"));
        changeStatus(admin, serviceId, "ACTIVE", 1, "恢复售卖", "service-status-on")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        mockMvc.perform(get("/api/services").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].serviceCode").value("SIGNAL"));
    }

    @Test
    void softDeleteHidesServiceAndKeepsCodeReserved() throws Exception {
        AdminSession admin = adminSession("service_delete_admin");
        long serviceId = createdServiceId(admin, "LINE", "LINE", "LINE", "LINE OTP", 0);

        deleteService(admin, serviceId, 0, "停止支持", "service-delete-001")
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin-api/services/{serviceId}", serviceId).session(admin.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_NOT_FOUND"));
        createService(admin, "LINE", "LINE", "LINE", "重新创建", 0,
                "ACTIVE", "service-delete-reuse")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_CODE_ALREADY_EXISTS"));

        Boolean deleted = jdbcTemplate.queryForObject(
                "select deleted from product_service where id = ?",
                Boolean.class,
                serviceId);
        assertTrue(Boolean.TRUE.equals(deleted));

        mockMvc.perform(get("/admin-api/services/recycle-bin").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].serviceCode").value("LINE"));
        mockMvc.perform(post("/admin-api/services/{serviceId}/restore", serviceId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 1}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"))
                .andExpect(jsonPath("$.data.version").value(2));
        assertFalse(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_service where id = ?", Boolean.class, serviceId)));
    }

    @Test
    void recycleBinServiceCanBePermanentlyDeletedFromDatabase() throws Exception {
        AdminSession admin = adminSession("service_purge_admin");
        long serviceId = createdServiceId(admin, "TELEGRAM", "Telegram", "Telegram", "OTP", 0);
        deleteService(admin, serviceId, 0, "移入回收站", "service-purge-soft")
                .andExpect(status().isOk());

        mockMvc.perform(delete("/admin-api/services/{serviceId}/purge", serviceId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "service-purge-hard")
                        .param("version", "1"))
                .andExpect(status().isOk());

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from product_service where id = ?", Integer.class, serviceId));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'SERVICE_PURGE' and result = 'SUCCESS' and trace_id = 'service-purge-hard'
                """, Integer.class));
    }

    @Test
    void serviceReferencedBySkuCanBeSoftDeletedButCannotBePurged() throws Exception {
        AdminSession admin = adminSession("service_in_use_admin");
        long serviceId = createdServiceId(admin, "DISCORD", "Discord", "Discord", "Discord OTP", 0);
        jdbcTemplate.update("""
                insert into product_country (country_code, name_cn, created_at, updated_at)
                values ('CA', '加拿大', current_timestamp, current_timestamp)
                """);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = 'CA'",
                Long.class);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, sale_price, currency, validity_seconds)
                values ('CA_DISCORD_ANY_CNY', ?, ?, 2.5000, 'CNY', 1200)
                """, countryId, serviceId);

        deleteService(admin, serviceId, 0, "", "service-delete-in-use")
                .andExpect(status().isOk());

        Boolean deleted = jdbcTemplate.queryForObject(
                "select deleted from product_service where id = ?",
                Boolean.class,
                serviceId);
        assertTrue(Boolean.TRUE.equals(deleted));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'SERVICE_DELETE' and result = 'SUCCESS'
                  and trace_id = 'service-delete-in-use'
                """, Integer.class));

        mockMvc.perform(delete("/admin-api/services/{serviceId}/purge", serviceId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "service-purge-in-use")
                        .param("version", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_IN_USE"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from product_service where id = ? and deleted = true",
                Integer.class,
                serviceId));
    }

    @Test
    void adminSearchSupportsStatusKeywordAndStablePagination() throws Exception {
        AdminSession admin = adminSession("service_search_admin");
        createdServiceId(admin, "TELEGRAM", "Telegram", "Telegram", "Telegram OTP", 20);
        long signalId = createdServiceId(admin, "SIGNAL", "Signal", "Signal Foundation", "Signal OTP", 10);
        changeStatus(admin, signalId, "INACTIVE", 0, "暂停", "service-search-status")
                .andExpect(status().isOk());

        mockMvc.perform(get("/admin-api/services")
                        .session(admin.session())
                        .param("status", "active")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].serviceCode").value("TELEGRAM"));
        mockMvc.perform(get("/admin-api/services")
                        .session(admin.session())
                        .param("keyword", "foundation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].serviceCode").value("SIGNAL"));
        mockMvc.perform(get("/admin-api/services")
                        .session(admin.session())
                        .param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_SERVICE_QUERY"));
    }

    @Test
    void serviceWriteRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        AdminSession admin = adminSession("service_audit_rollback_admin");
        jdbcTemplate.execute("drop table sys_operation_log");

        createService(admin, "VIBER", "Viber", "Rakuten", "Viber OTP", 0,
                "ACTIVE", "service-audit-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from product_service where service_code = 'VIBER'",
                Integer.class));
    }

    private AdminSession adminSession(String username) throws Exception {
        register(username);
        grantAdminRole(username);
        MockHttpSession session = loginSession(username);
        return new AdminSession(session, csrfToken(session));
    }

    private void register(String username) throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated());
    }

    private MockHttpSession loginSession(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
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
        int inserted = jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp
                from sys_user u
                join sys_role r on r.role_code = 'ADMIN'
                where u.username = ?
                """, username);
        assertEquals(1, inserted);
    }

    private void insertService(String code, String name, String status, int sortNo) {
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted, created_at, updated_at)
                values (?, ?, ?, ?, 0, false, current_timestamp, current_timestamp)
                """, code, name, sortNo, status);
    }

    private long createdServiceId(
            AdminSession admin,
            String code,
            String name,
            String platformName,
            String description,
            int sortNo) throws Exception {
        MvcResult result = createService(
                admin, code, name, platformName, description, sortNo, "ACTIVE", "create-" + code)
                .andExpect(status().isCreated())
                .andReturn();
        Number serviceId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return serviceId.longValue();
    }

    private ResultActions createService(
            AdminSession admin,
            String code,
            String name,
            String platformName,
            String description,
            int sortNo,
            String statusValue,
            String requestId) throws Exception {
        return mockMvc.perform(post("/admin-api/services")
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .with(request -> {
                    request.setRemoteAddr("203.0.113.21");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(serviceJson(code, name, platformName, description, sortNo, statusValue)));
    }

    private ResultActions updateService(
            AdminSession admin,
            long serviceId,
            String code,
            String name,
            String platformName,
            String description,
            int sortNo,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(put("/admin-api/services/{serviceId}", serviceId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "serviceCode": "%s",
                          "serviceName": "%s",
                          "platformName": "%s",
                          "description": "%s",
                          "sortNo": %d,
                          "version": %d,
                          "reason": "%s"
                        }
                        """.formatted(code, name, platformName, description, sortNo, version, reason)));
    }

    private ResultActions changeStatus(
            AdminSession admin,
            long serviceId,
            String statusValue,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(patch("/admin-api/services/{serviceId}/status", serviceId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "status": "%s",
                          "version": %d,
                          "reason": "%s"
                        }
                        """.formatted(statusValue, version, reason)));
    }

    private ResultActions deleteService(
            AdminSession admin,
            long serviceId,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(delete("/admin-api/services/{serviceId}", serviceId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .param("version", Long.toString(version))
                .param("reason", reason));
    }

    private static String serviceJson(
            String code,
            String name,
            String platformName,
            String description,
            int sortNo,
            String statusValue) {
        return """
                {
                  "serviceCode": "%s",
                  "serviceName": "%s",
                  "platformName": "%s",
                  "description": "%s",
                  "sortNo": %d,
                  "status": "%s"
                }
                """.formatted(code, name, platformName, description, sortNo, statusValue);
    }

    private record AdminSession(MockHttpSession session, String csrfToken) {
    }
}
