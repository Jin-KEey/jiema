package com.apistation.auth;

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

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/sql/auth-registration-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class OperationAuditIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OperationAuditIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void successfulStatusChangeCreatesSearchableSanitizedAudit() throws Exception {
        long targetUserId = register("audit_success_target");
        long operatorUserId = register("audit_success_admin");
        grantAdminRole("audit_success_admin");
        MockHttpSession adminSession = loginSession("audit_success_admin");
        String csrfToken = csrfToken(adminSession);

        changeStatus(
                adminSession,
                csrfToken,
                targetUserId,
                "DISABLED",
                "人工复核 password=raw-secret token=raw-token",
                "audit-request-001")
                .andExpect(status().isOk());

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("operatorId", Long.toString(operatorUserId))
                        .param("operation", "USER_STATUS_CHANGE")
                        .param("result", "SUCCESS")
                        .param("targetType", "USER")
                        .param("targetId", Long.toString(targetUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].operatorId").value(operatorUserId))
                .andExpect(jsonPath("$.data.items[0].operatorType").value("ADMIN"))
                .andExpect(jsonPath("$.data.items[0].module").value("AUTH"))
                .andExpect(jsonPath("$.data.items[0].operation").value("USER_STATUS_CHANGE"))
                .andExpect(jsonPath("$.data.items[0].targetType").value("USER"))
                .andExpect(jsonPath("$.data.items[0].targetId").value(Long.toString(targetUserId)))
                .andExpect(jsonPath("$.data.items[0].result").value("SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].detail.previousStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.items[0].detail.currentStatus").value("DISABLED"))
                .andExpect(jsonPath("$.data.items[0].detail.reason").value(
                        "人工复核 password=[REDACTED] token=[REDACTED]"))
                .andExpect(jsonPath("$.data.items[0].clientIp").value("203.0.113.10"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("audit-request-001"))
                .andExpect(content().string(not(containsString("raw-secret"))))
                .andExpect(content().string(not(containsString("raw-token"))));
    }

    @Test
    void rejectedStatusChangesPersistFailureAuditsWithoutChangingUsers() throws Exception {
        long targetUserId = register("audit_failure_target");
        long operatorUserId = register("audit_failure_admin");
        grantAdminRole("audit_failure_admin");
        MockHttpSession adminSession = loginSession("audit_failure_admin");
        String csrfToken = csrfToken(adminSession);

        changeStatus(adminSession, csrfToken, operatorUserId, "DISABLED", "禁止自我禁用", "audit-failed-self")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_CANNOT_CHANGE_OWN_STATUS"));
        changeStatus(adminSession, csrfToken, targetUserId, "ACTIVE", "重复状态", "audit-failed-repeat")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_STATUS_TRANSITION"));

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("operatorId", Long.toString(operatorUserId))
                        .param("result", "FAILED")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items[0].result").value("FAILED"))
                .andExpect(jsonPath("$.data.items[1].result").value("FAILED"));

        List<String> errorCodes = jdbcTemplate.queryForList(
                "select detail_json from sys_operation_log where result = 'FAILED' order by id",
                String.class);
        assertEquals(2, errorCodes.size());
        assertTrue(errorCodes.get(0).contains("AUTH_CANNOT_CHANGE_OWN_STATUS"));
        assertTrue(errorCodes.get(1).contains("AUTH_INVALID_STATUS_TRANSITION"));
        assertEquals("ACTIVE", userStatus("audit_failure_target"));
        assertEquals("ACTIVE", userStatus("audit_failure_admin"));
    }

    @Test
    void missingTargetUserCreatesFailureAuditWithStableNotFoundError() throws Exception {
        long operatorUserId = register("audit_missing_target_admin");
        grantAdminRole("audit_missing_target_admin");
        MockHttpSession adminSession = loginSession("audit_missing_target_admin");
        String csrfToken = csrfToken(adminSession);
        long missingTargetId = 999_999L;

        changeStatus(
                adminSession,
                csrfToken,
                missingTargetId,
                "DISABLED",
                "不存在用户测试",
                "audit-missing-target")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("AUTH_USER_NOT_FOUND"));

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("operatorId", Long.toString(operatorUserId))
                        .param("targetId", Long.toString(missingTargetId))
                        .param("result", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].detail.errorCode").value("AUTH_USER_NOT_FOUND"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("audit-missing-target"));
    }

    @Test
    void normalUserCannotQueryOperationAudits() throws Exception {
        register("audit_query_normal_user");
        MockHttpSession normalSession = loginSession("audit_query_normal_user");

        mockMvc.perform(get("/admin-api/audit/operations").session(normalSession))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void auditQuerySupportsStablePaginationAndFilters() throws Exception {
        long firstTargetId = register("audit_page_target_one");
        long secondTargetId = register("audit_page_target_two");
        register("audit_page_admin");
        grantAdminRole("audit_page_admin");
        MockHttpSession adminSession = loginSession("audit_page_admin");
        String csrfToken = csrfToken(adminSession);

        changeStatus(adminSession, csrfToken, firstTargetId, "DISABLED", "第一次", "audit-page-1")
                .andExpect(status().isOk());
        changeStatus(adminSession, csrfToken, firstTargetId, "ACTIVE", "第二次", "audit-page-2")
                .andExpect(status().isOk());
        changeStatus(adminSession, csrfToken, secondTargetId, "DISABLED", "第三次", "audit-page-3")
                .andExpect(status().isOk());

        MvcResult firstPage = mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("result", "success")
                        .param("from", "2020-01-01T00:00:00")
                        .param("to", "2030-01-01T00:00:00")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andReturn();
        MvcResult secondPage = mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("result", "SUCCESS")
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andReturn();

        Number newestId = JsonPath.read(firstPage.getResponse().getContentAsString(), "$.data.items[0].id");
        Number oldestId = JsonPath.read(secondPage.getResponse().getContentAsString(), "$.data.items[0].id");
        assertTrue(newestId.longValue() > oldestId.longValue());

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("targetId", Long.toString(firstTargetId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @Test
    void invalidAuditQueryIsRejected() throws Exception {
        register("audit_invalid_query_admin");
        grantAdminRole("audit_invalid_query_admin");
        MockHttpSession adminSession = loginSession("audit_invalid_query_admin");

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("result", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_AUDIT_QUERY"));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("from", "2026-08-01T00:00:00")
                        .param("to", "2026-07-01T00:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_AUDIT_QUERY"));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(adminSession)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_AUDIT_QUERY"));
    }

    @Test
    void statusChangeRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        long targetUserId = register("audit_rollback_target");
        register("audit_rollback_admin");
        grantAdminRole("audit_rollback_admin");
        MockHttpSession adminSession = loginSession("audit_rollback_admin");
        String csrfToken = csrfToken(adminSession);
        jdbcTemplate.execute("drop table sys_operation_log");

        changeStatus(adminSession, csrfToken, targetUserId, "DISABLED", "审计回滚测试", "audit-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals("ACTIVE", userStatus("audit_rollback_target"));
    }

    @Test
    void failureAuditWriteFailureDoesNotMaskOriginalBusinessError() throws Exception {
        long operatorUserId = register("audit_failure_write_admin");
        grantAdminRole("audit_failure_write_admin");
        MockHttpSession adminSession = loginSession("audit_failure_write_admin");
        String csrfToken = csrfToken(adminSession);
        jdbcTemplate.execute("drop table sys_operation_log");

        changeStatus(
                adminSession,
                csrfToken,
                operatorUserId,
                "DISABLED",
                "失败审计不可用测试",
                "audit-failure-write")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_CANNOT_CHANGE_OWN_STATUS"));

        assertEquals("ACTIVE", userStatus("audit_failure_write_admin"));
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

    private ResultActions changeStatus(
            MockHttpSession session,
            String csrfToken,
            long userId,
            String status,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(patch("/admin-api/users/{userId}/status", userId)
                .session(session)
                .header("X-CSRF-TOKEN", csrfToken)
                .header("X-Request-Id", requestId)
                .with(request -> {
                    request.setRemoteAddr("203.0.113.10");
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "status": "%s",
                          "reason": "%s"
                        }
                        """.formatted(status, reason)));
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

    private String userStatus(String username) {
        return jdbcTemplate.queryForObject(
                "select status from sys_user where username = ?",
                String.class,
                username);
    }
}
