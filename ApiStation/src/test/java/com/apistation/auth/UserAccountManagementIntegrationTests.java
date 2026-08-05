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

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
@Sql(scripts = "/sql/auth-registration-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class UserAccountManagementIntegrationTests {

    private static final String CURRENT_PASSWORD = "StrongPass123!";
    private static final String NEW_PASSWORD = "NewStrongPass456!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    UserAccountManagementIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void passwordChangeRequiresCsrf() throws Exception {
        register("password_csrf_user");
        MockHttpSession session = loginSession("password_csrf_user", CURRENT_PASSWORD);

        changePassword(session, null, CURRENT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        login("password_csrf_user", CURRENT_PASSWORD)
                .andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordIsRejectedWithoutEndingSession() throws Exception {
        register("wrong_current_password_user");
        MockHttpSession session = loginSession("wrong_current_password_user", CURRENT_PASSWORD);
        String csrfToken = csrfToken(session);

        changePassword(session, csrfToken, "WrongPass123!", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INCORRECT"))
                .andExpect(content().string(not(containsString("WrongPass123!"))));
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk());
    }

    @Test
    void weakAndReusedNewPasswordsAreRejected() throws Exception {
        register("password_policy_user");
        MockHttpSession session = loginSession("password_policy_user", CURRENT_PASSWORD);
        String csrfToken = csrfToken(session);

        changePassword(session, csrfToken, CURRENT_PASSWORD, "weakpass")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("newPassword"));
        changePassword(session, csrfToken, CURRENT_PASSWORD, CURRENT_PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_PASSWORD_REUSE_NOT_ALLOWED"));
    }

    @Test
    void successfulPasswordChangeInvalidatesSessionAndReplacesPassword() throws Exception {
        register("password_change_user");
        MockHttpSession session = loginSession("password_change_user", CURRENT_PASSWORD);
        String csrfToken = csrfToken(session);

        changePassword(session, csrfToken, CURRENT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"))
                .andExpect(content().string(not(containsString(NEW_PASSWORD))));

        assertTrue(session.isInvalid());
        login("password_change_user", CURRENT_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"));
        login("password_change_user", NEW_PASSWORD)
                .andExpect(status().isOk());
        String passwordHash = jdbcTemplate.queryForObject(
                "select password_hash from sys_user where username = 'password_change_user'",
                String.class);
        assertNotNull(passwordHash);
        assertTrue(passwordHash.startsWith("{bcrypt}"));
        assertTrue(!passwordHash.contains(NEW_PASSWORD));
    }

    @Test
    void normalUserCannotChangeAnotherUsersStatus() throws Exception {
        long targetUserId = register("status_target_user");
        register("normal_status_operator");
        MockHttpSession session = loginSession("normal_status_operator", CURRENT_PASSWORD);
        String csrfToken = csrfToken(session);

        changeStatus(session, csrfToken, targetUserId, "DISABLED", "普通用户越权测试")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        assertEquals("ACTIVE", userStatus("status_target_user"));
    }

    @Test
    void adminCanDisableExistingSessionAndReactivateUser() throws Exception {
        long targetUserId = register("managed_status_user");
        register("status_admin");
        grantAdminRole("status_admin");
        MockHttpSession targetSession = loginSession("managed_status_user", CURRENT_PASSWORD);
        MockHttpSession adminSession = loginSession("status_admin", CURRENT_PASSWORD);
        String adminCsrfToken = csrfToken(adminSession);

        changeStatus(adminSession, adminCsrfToken, targetUserId, "DISABLED", "安全测试禁用")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previousStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.currentStatus").value("DISABLED"));
        assertEquals("DISABLED", userStatus("managed_status_user"));

        mockMvc.perform(get("/api/auth/me").session(targetSession))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        assertTrue(targetSession.isInvalid());
        login("managed_status_user", CURRENT_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_UNAVAILABLE"));

        changeStatus(adminSession, adminCsrfToken, targetUserId, "ACTIVE", "安全测试恢复")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.previousStatus").value("DISABLED"))
                .andExpect(jsonPath("$.data.currentStatus").value("ACTIVE"));
        login("managed_status_user", CURRENT_PASSWORD)
                .andExpect(status().isOk());
    }

    @Test
    void adminCannotChangeOwnStatusOrRepeatCurrentStatus() throws Exception {
        long targetUserId = register("unchanged_status_user");
        long adminUserId = register("self_status_admin");
        grantAdminRole("self_status_admin");
        MockHttpSession adminSession = loginSession("self_status_admin", CURRENT_PASSWORD);
        String csrfToken = csrfToken(adminSession);

        changeStatus(adminSession, csrfToken, adminUserId, "DISABLED", "禁止自我禁用")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_CANNOT_CHANGE_OWN_STATUS"));
        changeStatus(adminSession, csrfToken, targetUserId, "ACTIVE", "重复状态测试")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_STATUS_TRANSITION"));
    }

    @Test
    void adminCannotUseLockedAsAManagedStatus() throws Exception {
        long targetUserId = register("invalid_status_user");
        register("invalid_status_admin");
        grantAdminRole("invalid_status_admin");
        MockHttpSession adminSession = loginSession("invalid_status_admin", CURRENT_PASSWORD);
        String csrfToken = csrfToken(adminSession);

        changeStatus(adminSession, csrfToken, targetUserId, "LOCKED", "人工锁定不允许")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, CURRENT_PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return userId.longValue();
    }

    private ResultActions login(String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "username": "%s",
                          "password": "%s"
                        }
                        """.formatted(username, password)));
    }

    private MockHttpSession loginSession(String username, String password) throws Exception {
        MvcResult result = login(username, password)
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

    private ResultActions changePassword(
            MockHttpSession session,
            String csrfToken,
            String currentPassword,
            String newPassword) throws Exception {
        var request = put("/api/auth/password")
                .session(session)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "currentPassword": "%s",
                          "newPassword": "%s"
                        }
                        """.formatted(currentPassword, newPassword));
        if (csrfToken != null) {
            request.header("X-CSRF-TOKEN", csrfToken);
        }
        return mockMvc.perform(request);
    }

    private ResultActions changeStatus(
            MockHttpSession session,
            String csrfToken,
            long userId,
            String status,
            String reason) throws Exception {
        return mockMvc.perform(patch("/admin-api/users/{userId}/status", userId)
                .session(session)
                .header("X-CSRF-TOKEN", csrfToken)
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
