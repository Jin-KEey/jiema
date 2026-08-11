package com.apistation.openapi;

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

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/openapi-client-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/openapi-client-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/openapi-client-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AdminApiClientManagementIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    AdminApiClientManagementIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void adminCanSearchInspectAndEmergencyDisableWithoutSeeingSecret() throws Exception {
        UserSession owner = userSession("admin_client_owner", false);
        CreatedCredential created = createClient(owner, "管理员可见客户端");
        UserSession admin = userSession("admin_client_operator", true);

        mockMvc.perform(get("/admin-api/api-clients")
                        .queryParam("userId", owner.userId().toString())
                        .queryParam("status", "ACTIVE")
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].userId").value(owner.userId()))
                .andExpect(jsonPath("$.data.items[0].clientId").value(created.clientId()))
                .andExpect(content().string(not(containsString(created.secret()))))
                .andExpect(content().string(not(containsString("secretHash"))))
                .andExpect(content().string(not(containsString("secretCiphertext"))));

        mockMvc.perform(get("/admin-api/api-clients/{clientId}", created.clientId())
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.userId").value(owner.userId()))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(content().string(not(containsString(created.secret()))));

        mockMvc.perform(post("/admin-api/api-clients/{clientId}/disable", created.clientId())
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .header("X-Request-Id", "admin-client-disable-test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "version": 0,
                                  "reason": "检测到异常调用，紧急止损"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.version").value(1));

        assertEquals("DISABLED", jdbcTemplate.queryForObject(
                "select status from api_client where client_id = ?",
                String.class,
                created.clientId()));
        assertEquals(admin.userId(), jdbcTemplate.queryForObject("""
                select operator_id from sys_operation_log
                where operation = 'ADMIN_API_CLIENT_DISABLE' and result = 'SUCCESS'
                """, Long.class));
        String detail = jdbcTemplate.queryForObject("""
                select detail_json from sys_operation_log
                where operation = 'ADMIN_API_CLIENT_DISABLE' and result = 'SUCCESS'
                """, String.class);
        assertTrue(detail.contains(owner.userId().toString()));
        assertTrue(detail.contains("检测到异常调用"));
        assertTrue(detail.contains("ACTIVE"));
        assertTrue(detail.contains("DISABLED"));
        assertFalse(detail.contains(created.secret()));
    }

    @Test
    void normalUserCannotUseAnyAdminApiClientEndpoint() throws Exception {
        UserSession user = userSession("admin_client_forbidden", false);

        mockMvc.perform(get("/admin-api/api-clients").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(get("/admin-api/api-clients/client_fixture_001").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void staleAdminDisableIsRejectedAndAuditedWithoutChangingState() throws Exception {
        UserSession owner = userSession("admin_client_stale_owner", false);
        CreatedCredential created = createClient(owner, "并发保护客户端");
        UserSession admin = userSession("admin_client_stale_operator", true);

        mockMvc.perform(post("/admin-api/api-clients/{clientId}/disable", created.clientId())
                        .session(admin.session())
                        .header("X-CSRF-TOKEN", admin.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "version": 9,
                                  "reason": "合成过期版本"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_STATE_CONFLICT"));

        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "select status from api_client where client_id = ?",
                String.class,
                created.clientId()));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'ADMIN_API_CLIENT_DISABLE' and result = 'FAILED'
                  and operator_id = ?
                """, Integer.class, admin.userId()));
    }

    private CreatedCredential createClient(UserSession owner, String clientName) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/api-clients")
                        .session(owner.session())
                        .header("X-CSRF-TOKEN", owner.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "clientName": "%s",
                                  "rateLimitPerMinute": 60,
                                  "expiresAt": null,
                                  "currentPassword": "%s"
                                }
                                """.formatted(clientName, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        return new CreatedCredential(
                JsonPath.read(result.getResponse().getContentAsString(), "$.data.client.clientId"),
                JsonPath.read(result.getResponse().getContentAsString(), "$.data.clientSecret"));
    }

    private UserSession userSession(String username, boolean admin) throws Exception {
        MvcResult registerResult = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(
                registerResult.getResponse().getContentAsString(), "$.data.id");
        if (admin) {
            assertEquals(1, jdbcTemplate.update("""
                    insert into sys_user_role (user_id, role_id, created_at)
                    select ?, id, current_timestamp from sys_role where role_code = 'ADMIN'
                    """, userId.longValue()));
        }
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertNotNull(session);
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn();
        String csrf = JsonPath.read(csrfResult.getResponse().getContentAsString(), "$.data.token");
        return new UserSession(userId.longValue(), session, csrf);
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record CreatedCredential(String clientId, String secret) {
    }
}
