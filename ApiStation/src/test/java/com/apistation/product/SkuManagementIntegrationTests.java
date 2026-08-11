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

import java.math.BigDecimal;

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
class SkuManagementIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    SkuManagementIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void sellableProductsRequireLoginFilterUnavailableAssociationsAndProtectAdminEndpoints() throws Exception {
        mockMvc.perform(get("/api/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        register("sku_normal_user");
        MockHttpSession session = loginSession("sku_normal_user");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long visibleSkuId = insertSku(
                "TELEGRAM_CN", master.countryId(), master.serviceId(), "ANY", "ACTIVE", 10);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted, created_at, updated_at)
                values ('SIGNAL', 'Signal', 0, 'INACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        Long inactiveServiceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = 'SIGNAL'", Long.class);
        insertSku("SIGNAL_CN", master.countryId(), inactiveServiceId, "ANY", "ACTIVE", 20);

        mockMvc.perform(get("/api/products").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(visibleSkuId))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN"));
        mockMvc.perform(get("/admin-api/skus").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void adminCreatesNormalizedDraftSkuWithExactPriceDefaultsAndControlledAudit() throws Exception {
        AdminSession admin = adminSession("sku_create_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");

        MvcResult result = mockMvc.perform(post("/admin-api/skus")
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "sku-create-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "skuCode": "telegram_cn",
                                  "countryId": %d,
                                  "serviceId": %d,
                                  "salePrice": 2.3400,
                                  "sortNo": 3
                                }
                                """.formatted(master.countryId(), master.serviceId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.skuCode").value("TELEGRAM_CN"))
                .andExpect(jsonPath("$.data.operatorCode").value("ANY"))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.validitySeconds").value(1200))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Number skuId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");

        BigDecimal storedPrice = jdbcTemplate.queryForObject(
                "select sale_price from product_sku where id = ?", BigDecimal.class, skuId.longValue());
        assertEquals("2.3400", storedPrice.toPlainString());
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "SKU_CREATE")
                        .param("targetId", skuId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].targetType").value("SKU"))
                .andExpect(jsonPath("$.data.items[0].detail.skuCode").value("TELEGRAM_CN"))
                .andExpect(jsonPath("$.data.items[0].detail.salePrice").value("2.3400"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("sku-create-001"));
    }

    @Test
    void skuWritesRequireCsrfValidateMoneyVersionAndProtectBothUniqueKeys() throws Exception {
        AdminSession admin = adminSession("sku_validation_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");

        mockMvc.perform(post("/admin-api/skus")
                        .session(admin.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(skuJson("TELEGRAM_CN", master, "ANY", "1.2500", "CNY", "ACTIVE", 0)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(post("/admin-api/skus")
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(skuJson("?", master, "ANY", "1.23456", "CN", "ACTIVE", -1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));

        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "ACTIVE", 0);
        mockMvc.perform(put("/admin-api/skus/{skuId}", skuId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "skuCode": "TELEGRAM_CN",
                                  "countryId": %d,
                                  "serviceId": %d,
                                  "operatorCode": "ANY",
                                  "salePrice": 1.2500,
                                  "currency": "CNY",
                                  "validitySeconds": 1200,
                                  "sortNo": 0,
                                  "reason": "漏传版本"
                                }
                                """.formatted(master.countryId(), master.serviceId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));

        createSku(admin, master, "TELEGRAM_CN", "MOBILE", "1.3500", "ACTIVE", 1, "sku-code-duplicate")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_CODE_ALREADY_EXISTS"));
        createSku(admin, master, "TELEGRAM_CN_2", "any", "1.3500", "ACTIVE", 1, "sku-dimension-duplicate")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_DIMENSION_ALREADY_EXISTS"));

        assertEquals(1, jdbcTemplate.queryForObject("select count(*) from product_sku", Integer.class));
    }

    @Test
    void createAndActivationRejectUnavailableCountryOrService() throws Exception {
        AdminSession admin = adminSession("sku_association_admin");
        MasterData master = insertMasterData("INACTIVE", "ACTIVE");

        createSku(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "DRAFT", 0, "sku-country-off")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_COUNTRY_NOT_AVAILABLE"));
        jdbcTemplate.update("update product_country set status = 'ACTIVE' where id = ?", master.countryId());
        jdbcTemplate.update("update product_service set status = 'INACTIVE' where id = ?", master.serviceId());
        createSku(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "DRAFT", 0, "sku-service-off")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_NOT_AVAILABLE"));

        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from product_sku", Integer.class));
    }

    @Test
    void adminUpdatesExactPriceWithVersionAndStaleVersionIsRejected() throws Exception {
        AdminSession admin = adminSession("sku_update_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "ACTIVE", 0);

        updateSku(admin, skuId, master, "telegram_cn", "any", "2.3456", 1800, 5, 3, 0,
                "调价 password=hidden", "sku-update-001")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skuCode").value("TELEGRAM_CN"))
                .andExpect(jsonPath("$.data.salePrice").value(2.3456))
                .andExpect(jsonPath("$.data.version").value(1));
        updateSku(admin, skuId, master, "TELEGRAM_CN", "ANY", "3.0000", 1800, 5, 3, 0,
                "旧版本调价", "sku-update-stale")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_STATE_CONFLICT"));

        assertEquals("2.3456", jdbcTemplate.queryForObject(
                "select sale_price from product_sku where id = ?", BigDecimal.class, skuId).toPlainString());
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "SKU_UPDATE")
                        .param("targetId", Long.toString(skuId))
                        .param("result", "SUCCESS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].detail.changedFields")
                        .value("salePrice,validitySeconds,dailyLimitPerUser,sortNo"))
                .andExpect(jsonPath("$.data.items[0].detail.reason")
                        .value("调价 password=[REDACTED]"))
                .andExpect(content().string(not(containsString("hidden"))));
    }

    @Test
    void statusControlsWebsiteVisibilityRejectsNoOpAndRechecksAssociations() throws Exception {
        AdminSession admin = adminSession("sku_status_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "DRAFT", 0);

        mockMvc.perform(get("/api/products").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        changeStatus(admin, skuId, "ACTIVE", 0, "发布", "sku-status-on")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        mockMvc.perform(get("/api/products").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN"));
        changeStatus(admin, skuId, "ACTIVE", 1, "重复发布", "sku-status-repeat")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_SKU_STATUS_TRANSITION"));
        changeStatus(admin, skuId, "INACTIVE", 1, "下架", "sku-status-off")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        jdbcTemplate.update("update product_service set status = 'INACTIVE' where id = ?", master.serviceId());
        changeStatus(admin, skuId, "ACTIVE", 2, "重新发布", "sku-status-association-off")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SERVICE_NOT_AVAILABLE"));
    }

    @Test
    void softDeleteHidesSkuAndKeepsCodeAndDimensionReserved() throws Exception {
        AdminSession admin = adminSession("sku_delete_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "DRAFT", 0);

        deleteSku(admin, skuId, 0, "停止销售", "sku-delete-001")
                .andExpect(status().isOk());
        mockMvc.perform(get("/admin-api/skus/{skuId}", skuId).session(admin.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_NOT_FOUND"));
        createSku(admin, master, "TELEGRAM_CN", "MOBILE", "1.3000", "DRAFT", 0, "sku-delete-code")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_CODE_ALREADY_EXISTS"));
        createSku(admin, master, "TELEGRAM_CN_NEW", "ANY", "1.3000", "DRAFT", 0, "sku-delete-dimension")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_DIMENSION_ALREADY_EXISTS"));

        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_sku where id = ?", Boolean.class, skuId)));

        mockMvc.perform(get("/admin-api/skus/recycle-bin").session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN"));
        mockMvc.perform(post("/admin-api/skus/{skuId}/restore", skuId)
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
                "select deleted from product_sku where id = ?", Boolean.class, skuId)));
    }

    @Test
    void recycleBinSkuPurgeRemovesProviderMappingsAndDatabaseRow() throws Exception {
        AdminSession admin = adminSession("sku_purge_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "DRAFT", 0);
        jdbcTemplate.update(
                "insert into provider_product_mapping (product_sku_id) values (?)", skuId);
        jdbcTemplate.update("""
                insert into provider_route_rule (rule_code, rule_name, product_sku_id)
                values ('SKU_PURGE_RULE', 'SKU purge rule', ?)
                """, skuId);
        deleteSku(admin, skuId, 0, "移入回收站", "sku-purge-soft")
                .andExpect(status().isOk());

        mockMvc.perform(delete("/admin-api/skus/{skuId}/purge", skuId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "sku-purge-hard")
                        .param("version", "1"))
                .andExpect(status().isOk());

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from provider_product_mapping where product_sku_id = ?",
                Integer.class, skuId));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from provider_route_rule where product_sku_id = ?",
                Integer.class, skuId));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from product_sku where id = ?", Integer.class, skuId));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'SKU_PURGE' and result = 'SUCCESS' and trace_id = 'sku-purge-hard'
                """, Integer.class));
    }

    @Test
    void skuReferencedByOrderCanBeSoftDeletedAndDependenciesAreDisabled() throws Exception {
        AdminSession admin = adminSession("sku_in_use_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        long skuId = createdSkuId(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "ACTIVE", 0);
        jdbcTemplate.update("insert into sms_order (product_sku_id) values (?)", skuId);
        jdbcTemplate.update(
                "insert into provider_product_mapping (product_sku_id) values (?)", skuId);
        jdbcTemplate.update("""
                insert into provider_route_rule (rule_code, rule_name, product_sku_id)
                values ('SKU_DELETE_RULE', 'SKU delete rule', ?)
                """, skuId);

        deleteSku(admin, skuId, 0, "", "sku-delete-in-use")
                .andExpect(status().isOk());

        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "select deleted from product_sku where id = ?", Boolean.class, skuId)));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'SKU_DELETE' and result = 'SUCCESS' and trace_id = 'sku-delete-in-use'
                """, Integer.class));
        assertEquals("INACTIVE", jdbcTemplate.queryForObject(
                "select status from provider_product_mapping where product_sku_id = ?",
                String.class,
                skuId));
        assertEquals("INACTIVE", jdbcTemplate.queryForObject(
                "select status from provider_route_rule where product_sku_id = ?",
                String.class,
                skuId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sms_order where product_sku_id = ?",
                Integer.class,
                skuId));

        mockMvc.perform(delete("/admin-api/skus/{skuId}/purge", skuId)
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .param("version", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_SKU_IN_USE"));
    }

    @Test
    void adminSearchAndWebsiteFiltersUseStablePaginationAndValidAssociations() throws Exception {
        AdminSession admin = adminSession("sku_search_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        createdSkuId(admin, master, "TELEGRAM_CN_ANY", "ANY", "1.2500", "ACTIVE", 20);
        createdSkuId(admin, master, "TELEGRAM_CN_MOBILE", "MOBILE", "1.3500", "INACTIVE", 10);

        mockMvc.perform(get("/admin-api/skus")
                        .session(admin.session())
                        .param("status", "active")
                        .param("countryId", master.countryId().toString())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN_ANY"));
        mockMvc.perform(get("/admin-api/skus")
                        .session(admin.session())
                        .param("keyword", "telegram"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].skuCode").value("TELEGRAM_CN_MOBILE"));
        mockMvc.perform(get("/api/products")
                        .session(admin.session())
                        .param("countryId", master.countryId().toString())
                        .param("serviceId", master.serviceId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get("/admin-api/skus").session(admin.session()).param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PRODUCT_INVALID_SKU_QUERY"));
    }

    @Test
    void skuWriteRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        AdminSession admin = adminSession("sku_audit_rollback_admin");
        MasterData master = insertMasterData("ACTIVE", "ACTIVE");
        jdbcTemplate.execute("drop table sys_operation_log");

        createSku(admin, master, "TELEGRAM_CN", "ANY", "1.2500", "ACTIVE", 0, "sku-audit-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from product_sku", Integer.class));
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
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated());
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

    private MasterData insertMasterData(String countryStatus, String serviceStatus) {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', '中国', 0, ?, 0, false, current_timestamp, current_timestamp)
                """, countryStatus);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted, created_at, updated_at)
                values ('TELEGRAM', 'Telegram', 'Telegram', 0, ?, 0, false, current_timestamp, current_timestamp)
                """, serviceStatus);
        return new MasterData(
                jdbcTemplate.queryForObject("select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject("select id from product_service where service_code = 'TELEGRAM'", Long.class));
    }

    private long insertSku(
            String skuCode,
            Long countryId,
            Long serviceId,
            String operatorCode,
            String skuStatus,
            int sortNo) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, sort_no, status, version, deleted, created_at, updated_at)
                values (?, ?, ?, ?, 1.2500, 'CNY', 1200, ?, ?, 0, false, current_timestamp, current_timestamp)
                """, skuCode, countryId, serviceId, operatorCode, sortNo, skuStatus);
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private long createdSkuId(
            AdminSession admin,
            MasterData master,
            String skuCode,
            String operatorCode,
            String price,
            String skuStatus,
            int sortNo) throws Exception {
        MvcResult result = createSku(
                admin, master, skuCode, operatorCode, price, skuStatus, sortNo, "create-" + skuCode)
                .andExpect(status().isCreated())
                .andReturn();
        Number skuId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return skuId.longValue();
    }

    private ResultActions createSku(
            AdminSession admin,
            MasterData master,
            String skuCode,
            String operatorCode,
            String price,
            String skuStatus,
            int sortNo,
            String requestId) throws Exception {
        return mockMvc.perform(post("/admin-api/skus")
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(skuJson(skuCode, master, operatorCode, price, "CNY", skuStatus, sortNo)));
    }

    private ResultActions updateSku(
            AdminSession admin,
            long skuId,
            MasterData master,
            String skuCode,
            String operatorCode,
            String price,
            int validitySeconds,
            Integer dailyLimit,
            int sortNo,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(put("/admin-api/skus/{skuId}", skuId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "skuCode":"%s","countryId":%d,"serviceId":%d,
                          "operatorCode":"%s","salePrice":%s,"currency":"cny",
                          "validitySeconds":%d,"dailyLimitPerUser":%s,"sortNo":%d,
                          "version":%d,"reason":"%s"
                        }
                        """.formatted(
                        skuCode, master.countryId(), master.serviceId(), operatorCode, price,
                        validitySeconds, dailyLimit == null ? "null" : dailyLimit, sortNo, version, reason)));
    }

    private ResultActions changeStatus(
            AdminSession admin,
            long skuId,
            String skuStatus,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(patch("/admin-api/skus/{skuId}/status", skuId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","version":%d,"reason":"%s"}
                        """.formatted(skuStatus, version, reason)));
    }

    private ResultActions deleteSku(
            AdminSession admin,
            long skuId,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(delete("/admin-api/skus/{skuId}", skuId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .param("version", Long.toString(version))
                .param("reason", reason));
    }

    private static String skuJson(
            String skuCode,
            MasterData master,
            String operatorCode,
            String price,
            String currency,
            String skuStatus,
            int sortNo) {
        return """
                {
                  "skuCode":"%s","countryId":%d,"serviceId":%d,
                  "operatorCode":"%s","salePrice":%s,"currency":"%s",
                  "validitySeconds":1200,"sortNo":%d,"status":"%s"
                }
                """.formatted(
                skuCode, master.countryId(), master.serviceId(), operatorCode,
                price, currency, sortNo, skuStatus);
    }

    private record AdminSession(MockHttpSession session, String csrfToken) {
    }

    private record MasterData(Long countryId, Long serviceId) {
    }
}
