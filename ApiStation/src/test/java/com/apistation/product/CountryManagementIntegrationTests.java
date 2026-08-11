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
class CountryManagementIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    CountryManagementIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void activeCountryListRequiresLoginAndAdminEndpointsRequireAdminRole() throws Exception {
        mockMvc.perform(get("/api/countries"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        register("country_normal_user");
        MockHttpSession normalSession = loginSession("country_normal_user");
        insertCountry("CN", "中国", "ACTIVE", 1);
        insertCountry("US", "美国", "INACTIVE", 2);

        mockMvc.perform(get("/api/countries").session(normalSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].countryCode").value("CN"));
        mockMvc.perform(get("/admin-api/countries").session(normalSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void adminCreatesNormalizedCountryAndWritesControlledAudit() throws Exception {
        AdminSession admin = adminSession("country_create_admin");

        MvcResult result = createCountry(
                admin,
                "us",
                "+1",
                "美国",
                "United States",
                10,
                "ACTIVE",
                "country-create-001")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.countryCode").value("US"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Number countryId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");

        assertEquals("US", jdbcTemplate.queryForObject(
                "select country_code from product_country where id = ?",
                String.class,
                countryId.longValue()));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "COUNTRY_CREATE")
                        .param("targetId", countryId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].module").value("PRODUCT"))
                .andExpect(jsonPath("$.data.items[0].detail.countryCode").value("US"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("country-create-001"));
    }

    @Test
    void countryWritesRequireCsrfAndValidationAndUniqueCodeAreStable() throws Exception {
        AdminSession admin = adminSession("country_validation_admin");

        mockMvc.perform(post("/admin-api/countries")
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(countryJson("CN", "+86", "中国", "China", 0, "ACTIVE")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(post("/admin-api/countries")
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(countryJson("?", "86", "", "China", -1, "ACTIVE")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));

        createCountry(admin, "cn", "+86", "中国", "China", 0, "ACTIVE", "country-unique-1")
                .andExpect(status().isCreated());
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = 'CN'",
                Long.class);
        mockMvc.perform(put("/admin-api/countries/{countryId}", countryId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "countryCode": "CN",
                                  "dialCode": "+86",
                                  "nameCn": "中国",
                                  "nameEn": "China",
                                  "sortNo": 0,
                                  "reason": "漏传版本"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        createCountry(admin, "CN", "+86", "中华人民共和国", "China", 1, "ACTIVE", "country-unique-2")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_CODE_ALREADY_EXISTS"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from product_country where country_code = 'CN'",
                Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_operation_log where operation = 'COUNTRY_CREATE' and result = 'FAILED'",
                Integer.class));
    }

    @Test
    void adminUpdatesCountryWithVersionAndStaleVersionIsRejected() throws Exception {
        AdminSession admin = adminSession("country_update_admin");
        long countryId = createdCountryId(admin, "GB", "+44", "英国", "United Kingdom", 3);

        updateCountry(admin, countryId, "gb", "+44", "英国", "Great Britain", 4, 0,
                "修正英文名 password=hidden", "country-update-001")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.countryCode").value("GB"))
                .andExpect(jsonPath("$.data.nameEn").value("Great Britain"))
                .andExpect(jsonPath("$.data.version").value(1));
        updateCountry(admin, countryId, "GB", "+44", "英国", "Britain", 5, 0,
                "旧版本更新", "country-update-stale")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_STATE_CONFLICT"));

        assertEquals("Great Britain", jdbcTemplate.queryForObject(
                "select name_en from product_country where id = ?",
                String.class,
                countryId));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "COUNTRY_UPDATE")
                        .param("targetId", Long.toString(countryId))
                        .param("result", "SUCCESS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].detail.changedFields").value("nameEn,sortNo"))
                .andExpect(jsonPath("$.data.items[0].detail.reason").value("修正英文名 password=[REDACTED]"))
                .andExpect(content().string(not(containsString("hidden"))));
    }

    @Test
    void statusChangeControlsWebsiteVisibilityAndRejectsNoOpTransition() throws Exception {
        AdminSession admin = adminSession("country_status_admin");
        long countryId = createdCountryId(admin, "JP", "+81", "日本", "Japan", 2);

        changeStatus(admin, countryId, "INACTIVE", 0, "暂停售卖", "country-status-off")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        mockMvc.perform(get("/api/countries").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        changeStatus(admin, countryId, "INACTIVE", 1, "重复停用", "country-status-repeat")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_COUNTRY_STATUS_TRANSITION"));
        changeStatus(admin, countryId, "ACTIVE", 1, "恢复售卖", "country-status-on")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        mockMvc.perform(get("/api/countries").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].countryCode").value("JP"));
    }

    @Test
    void softDeleteHidesCountryAndKeepsCodeReserved() throws Exception {
        AdminSession admin = adminSession("country_delete_admin");
        long countryId = createdCountryId(admin, "DE", "+49", "德国", "Germany", 0);

        deleteCountry(admin, countryId, 0, "停止支持", "country-delete-001")
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin-api/countries/{countryId}", countryId).session(admin.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_NOT_FOUND"));
        createCountry(admin, "DE", "+49", "德国", "Germany", 0, "ACTIVE", "country-delete-reuse")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_CODE_ALREADY_EXISTS"));

        Boolean deleted = jdbcTemplate.queryForObject(
                "select deleted from product_country where id = ?",
                Boolean.class,
                countryId);
        assertTrue(Boolean.TRUE.equals(deleted));

        mockMvc.perform(get("/admin-api/countries/recycle-bin").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].countryCode").value("DE"));
        mockMvc.perform(post("/admin-api/countries/{countryId}/restore", countryId)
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
                "select deleted from product_country where id = ?", Boolean.class, countryId)));
    }

    @Test
    void recycleBinCountryCanBePermanentlyDeletedFromDatabase() throws Exception {
        AdminSession admin = adminSession("country_purge_admin");
        long countryId = createdCountryId(admin, "DE", "+49", "德国", "Germany", 0);
        deleteCountry(admin, countryId, 0, "移入回收站", "country-purge-soft")
                .andExpect(status().isOk());

        mockMvc.perform(delete("/admin-api/countries/{countryId}/purge", countryId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "country-purge-hard")
                        .param("version", "1"))
                .andExpect(status().isOk());

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from product_country where id = ?", Integer.class, countryId));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'COUNTRY_PURGE' and result = 'SUCCESS' and trace_id = 'country-purge-hard'
                """, Integer.class));
    }

    @Test
    void countryReferencedBySkuCanBeSoftDeletedButCannotBePurged() throws Exception {
        AdminSession admin = adminSession("country_in_use_admin");
        long countryId = createdCountryId(admin, "CA", "+1", "加拿大", "Canada", 0);
        jdbcTemplate.update("""
                insert into product_service (service_code, service_name)
                values ('telegram', 'Telegram')
                """);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = 'telegram'",
                Long.class);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, sale_price, currency, validity_seconds)
                values ('CA_TELEGRAM_ANY_CNY', ?, ?, 2.5000, 'CNY', 1200)
                """, countryId, serviceId);

        deleteCountry(admin, countryId, 0, "", "country-delete-in-use")
                .andExpect(status().isOk());

        Boolean deleted = jdbcTemplate.queryForObject(
                "select deleted from product_country where id = ?",
                Boolean.class,
                countryId);
        assertTrue(Boolean.TRUE.equals(deleted));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'COUNTRY_DELETE' and result = 'SUCCESS'
                  and trace_id = 'country-delete-in-use'
                """, Integer.class));

        mockMvc.perform(delete("/admin-api/countries/{countryId}/purge", countryId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "country-purge-in-use")
                        .param("version", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_IN_USE"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from product_country where id = ? and deleted = true",
                Integer.class,
                countryId));
    }

    @Test
    void adminSearchSupportsStatusKeywordAndStablePagination() throws Exception {
        AdminSession admin = adminSession("country_search_admin");
        createdCountryId(admin, "AU", "+61", "澳大利亚", "Australia", 20);
        long brazilId = createdCountryId(admin, "BR", "+55", "巴西", "Brazil", 10);
        changeStatus(admin, brazilId, "INACTIVE", 0, "暂停", "country-search-status")
                .andExpect(status().isOk());

        mockMvc.perform(get("/admin-api/countries")
                        .session(admin.session())
                        .param("status", "active")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].countryCode").value("AU"));
        mockMvc.perform(get("/admin-api/countries")
                        .session(admin.session())
                        .param("keyword", "brazil"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].countryCode").value("BR"));
        mockMvc.perform(get("/admin-api/countries")
                        .session(admin.session())
                        .param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_COUNTRY_QUERY"));
    }

    @Test
    void countryWriteRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        AdminSession admin = adminSession("country_audit_rollback_admin");
        jdbcTemplate.execute("drop table sys_operation_log");

        createCountry(admin, "FR", "+33", "法国", "France", 0, "ACTIVE", "country-audit-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from product_country where country_code = 'FR'",
                Integer.class));
    }

    private AdminSession adminSession(String username) throws Exception {
        register(username);
        grantAdminRole(username);
        MockHttpSession session = loginSession(username);
        return new AdminSession(session, csrfToken(session));
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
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

    private void insertCountry(String code, String nameCn, String status, int sortNo) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values (?, ?, ?, ?, 0, false, current_timestamp, current_timestamp)
                """, code, nameCn, sortNo, status);
    }

    private long createdCountryId(
            AdminSession admin,
            String code,
            String dialCode,
            String nameCn,
            String nameEn,
            int sortNo) throws Exception {
        MvcResult result = createCountry(
                admin, code, dialCode, nameCn, nameEn, sortNo, "ACTIVE", "create-" + code)
                .andExpect(status().isCreated())
                .andReturn();
        Number countryId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return countryId.longValue();
    }

    private ResultActions createCountry(
            AdminSession admin,
            String code,
            String dialCode,
            String nameCn,
            String nameEn,
            int sortNo,
            String statusValue,
            String requestId) throws Exception {
        return mockMvc.perform(post("/admin-api/countries")
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .with(request -> {
                    request.setRemoteAddr("203.0.113.20");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(countryJson(code, dialCode, nameCn, nameEn, sortNo, statusValue)));
    }

    private ResultActions updateCountry(
            AdminSession admin,
            long countryId,
            String code,
            String dialCode,
            String nameCn,
            String nameEn,
            int sortNo,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(put("/admin-api/countries/{countryId}", countryId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "countryCode": "%s",
                          "dialCode": "%s",
                          "nameCn": "%s",
                          "nameEn": "%s",
                          "sortNo": %d,
                          "version": %d,
                          "reason": "%s"
                        }
                        """.formatted(code, dialCode, nameCn, nameEn, sortNo, version, reason)));
    }

    private ResultActions changeStatus(
            AdminSession admin,
            long countryId,
            String statusValue,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(patch("/admin-api/countries/{countryId}/status", countryId)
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

    private ResultActions deleteCountry(
            AdminSession admin,
            long countryId,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(delete("/admin-api/countries/{countryId}", countryId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .param("version", Long.toString(version))
                .param("reason", reason));
    }

    private static String countryJson(
            String code,
            String dialCode,
            String nameCn,
            String nameEn,
            int sortNo,
            String statusValue) {
        return """
                {
                  "countryCode": "%s",
                  "dialCode": "%s",
                  "nameCn": "%s",
                  "nameEn": "%s",
                  "sortNo": %d,
                  "status": "%s"
                }
                """.formatted(code, dialCode, nameCn, nameEn, sortNo, statusValue);
    }

    private record AdminSession(MockHttpSession session, String csrfToken) {
    }
}
