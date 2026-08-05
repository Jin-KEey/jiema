package com.apistation.auth;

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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/sql/auth-registration-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class UserSessionIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    UserSessionIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void successfulLoginCreatesSessionAndCurrentUserCanBeRead() throws Exception {
        register("Session_User");

        MvcResult loginResult = login("SESSION_USER", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"))
                .andExpect(jsonPath("$.data.username").value("session_user"))
                .andExpect(jsonPath("$.data.roles[0]").value("USER"))
                .andExpect(content().string(not(containsString(PASSWORD))))
                .andExpect(content().string(not(containsString("passwordHash"))))
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);

        assertNotNull(session);
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("session_user"))
                .andExpect(jsonPath("$.data.roles[0]").value("USER"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_login_log where result = 'SUCCESS' and trace_id is not null",
                Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_user where username = 'session_user' and last_login_at is not null",
                Integer.class));
    }

    @Test
    void wrongPasswordAndUnknownUserReturnTheSameSafeError() throws Exception {
        register("Known_User");

        ResultActions wrongPassword = login("known_user", "WrongPass123!")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"))
                .andExpect(content().string(not(containsString("WrongPass123!"))));
        ResultActions unknownUser = login("unknown_user", "WrongPass123!")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"))
                .andExpect(jsonPath("$.message").value("用户名或密码错误"));

        assertEquals(
                wrongPassword.andReturn().getResponse().getStatus(),
                unknownUser.andReturn().getResponse().getStatus());
        assertEquals(1, jdbcTemplate.queryForObject(
                "select login_failed_count from sys_user where username = 'known_user'",
                Integer.class));
        assertEquals(2, jdbcTemplate.queryForObject(
                "select count(*) from sys_login_log where failure_reason = 'BAD_CREDENTIALS'",
                Integer.class));
    }

    @Test
    void fifthFailedAttemptLocksAccountForFifteenMinutes() throws Exception {
        register("Lock_User");

        for (int attempt = 0; attempt < 5; attempt++) {
            login("lock_user", "WrongPass123!")
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"));
        }

        assertEquals("LOCKED", jdbcTemplate.queryForObject(
                "select status from sys_user where username = 'lock_user'",
                String.class));
        assertEquals(5, jdbcTemplate.queryForObject(
                "select login_failed_count from sys_user where username = 'lock_user'",
                Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_user where username = 'lock_user' and locked_until > current_timestamp",
                Integer.class));
        login("lock_user", PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("账号暂不可登录"));
    }

    @Test
    void disabledUserCannotLoginWithCorrectPassword() throws Exception {
        register("Disabled_User");
        jdbcTemplate.update("update sys_user set status = 'DISABLED' where username = 'disabled_user'");

        login("disabled_user", PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_UNAVAILABLE"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_login_log where result = 'DISABLED' and failure_reason = 'ACCOUNT_UNAVAILABLE'",
                Integer.class));
    }

    @Test
    void expiredTemporaryLockIsReleasedOnSuccessfulLogin() throws Exception {
        register("Expired_Lock_User");
        jdbcTemplate.update("""
                update sys_user
                set status = 'LOCKED', login_failed_count = 5, locked_until = dateadd('MINUTE', -1, current_timestamp)
                where username = 'expired_lock_user'
                """);

        login("expired_lock_user", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("expired_lock_user"));

        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_user
                where username = 'expired_lock_user'
                  and status = 'ACTIVE'
                  and login_failed_count = 0
                  and locked_until is null
                """, Integer.class));
    }

    @Test
    void activeSessionIsInvalidatedWhenAccountBecomesLocked() throws Exception {
        register("Session_Locked_User");
        MockHttpSession session = loginSession("session_locked_user");
        jdbcTemplate.update("""
                update sys_user
                set status = 'LOCKED', login_failed_count = 5,
                    locked_until = dateadd('MINUTE', 15, current_timestamp)
                where username = 'session_locked_user'
                """);

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        assertTrue(session.isInvalid());
    }

    @Test
    void activeSessionIsInvalidatedWhenAccountIsSoftDeleted() throws Exception {
        register("Session_Deleted_User");
        MockHttpSession session = loginSession("session_deleted_user");
        jdbcTemplate.update("update sys_user set deleted = true where username = 'session_deleted_user'");

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        assertTrue(session.isInvalid());
    }

    @Test
    void activeSessionReleasesExpiredTemporaryLock() throws Exception {
        register("Session_Expired_Lock_User");
        MockHttpSession session = loginSession("session_expired_lock_user");
        jdbcTemplate.update("""
                update sys_user
                set status = 'LOCKED', login_failed_count = 5,
                    locked_until = dateadd('MINUTE', -1, current_timestamp)
                where username = 'session_expired_lock_user'
                """);

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("session_expired_lock_user"));

        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_user
                where username = 'session_expired_lock_user'
                  and status = 'ACTIVE'
                  and login_failed_count = 0
                  and locked_until is null
                """, Integer.class));
    }

    @Test
    void csrfProtectedLogoutInvalidatesSession() throws Exception {
        register("Logout_User");
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.headerName").value("X-CSRF-TOKEN"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) csrfResult.getRequest().getSession(false);
        String csrfToken = com.jayway.jsonpath.JsonPath.read(
                csrfResult.getResponse().getContentAsString(),
                "$.data.token");

        assertNotNull(session);
        login(session, "logout_user", PASSWORD)
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/logout").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(post("/api/auth/logout")
                        .session(session)
                        .header("X-CSRF-TOKEN", csrfToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"));

        assertTrue(session.isInvalid());
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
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

    private ResultActions login(String username, String password) throws Exception {
        return login(null, username, password);
    }

    private ResultActions login(MockHttpSession session, String username, String password) throws Exception {
        var request = post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "username": "%s",
                          "password": "%s"
                        }
                        """.formatted(username, password));
        if (session != null) {
            request.session(session);
        }
        return mockMvc.perform(request);
    }

    private MockHttpSession loginSession(String username) throws Exception {
        MvcResult result = login(username, PASSWORD)
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }
}
