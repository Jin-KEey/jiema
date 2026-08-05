package com.apistation.auth;

import com.apistation.common.api.response.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
@Import(SecurityAuthorizationIntegrationTests.SecurityTestController.class)
@Sql(scripts = "/sql/auth-registration-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SecurityAuthorizationIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationContext applicationContext;

    @Autowired
    SecurityAuthorizationIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            ApplicationContext applicationContext) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.applicationContext = applicationContext;
    }

    @Test
    void anonymousApiRequestUsesUnifiedUnauthorizedResponse() throws Exception {
        mockMvc.perform(get("/api/security-test/user"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("请先完成身份认证"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void normalUserCanUseUserApiButCannotUseAdminApi() throws Exception {
        register("normal_security_user");
        MockHttpSession session = (MockHttpSession) login("normal_security_user")
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);
        assertNotNull(session);

        mockMvc.perform(get("/api/security-test/user").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("USER"));
        mockMvc.perform(get("/admin-api/security-test/admin").session(session))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("没有权限执行该操作"));
        mockMvc.perform(get("/api/security-test/admin-method").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void adminRoleLoadedFromDatabaseCanUseAdminApi() throws Exception {
        register("security_admin");
        grantAdminRole("security_admin");

        MvcResult loginResult = login("security_admin")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", hasItem("ADMIN")))
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);

        mockMvc.perform(get("/admin-api/security-test/admin").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("ADMIN"));
        mockMvc.perform(get("/api/security-test/admin-method").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("METHOD_ADMIN"));
    }

    @Test
    void roleGrantAndRevocationRefreshExistingSessionImmediately() throws Exception {
        register("dynamic_role_user");
        MockHttpSession session = (MockHttpSession) login("dynamic_role_user")
                .andExpect(status().isOk())
                .andReturn()
                .getRequest()
                .getSession(false);
        assertNotNull(session);

        mockMvc.perform(get("/admin-api/security-test/admin").session(session))
                .andExpect(status().isForbidden());

        grantAdminRole("dynamic_role_user");
        mockMvc.perform(get("/admin-api/security-test/admin").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("ADMIN"));
        mockMvc.perform(get("/api/security-test/admin-method").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("METHOD_ADMIN"));

        revokeAdminRole("dynamic_role_user");
        mockMvc.perform(get("/admin-api/security-test/admin").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(get("/api/security-test/admin-method").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(get("/api/security-test/user").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope").value("USER"));
    }

    @Test
    void futureOpenApiIsDeniedEvenForAdminSession() throws Exception {
        register("closed_open_api_admin");
        grantAdminRole("closed_open_api_admin");
        MockHttpSession session = (MockHttpSession) login("closed_open_api_admin")
                .andReturn()
                .getRequest()
                .getSession(false);

        mockMvc.perform(get("/open-api/v1/security-test").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void unknownPathsFailClosedForAuthenticatedUsers() throws Exception {
        register("fail_closed_user");
        MockHttpSession session = (MockHttpSession) login("fail_closed_user")
                .andReturn()
                .getRequest()
                .getSession(false);

        mockMvc.perform(get("/internal/security-test").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void productionContextUsesOnlyDatabaseUserDetailsService() {
        Map<String, UserDetailsService> services = applicationContext.getBeansOfType(UserDetailsService.class);

        assertEquals(1, services.size());
        assertTrue(services.values().iterator().next().getClass().getName()
                .endsWith("DatabaseUserDetailsService"));
    }

    @Test
    void documentationPathIsPublicEvenWhenDocumentationIsDisabledInTests() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"));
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

    private ResultActions login(String username) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "username": "%s",
                          "password": "%s"
                        }
                        """.formatted(username, PASSWORD)));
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

    private void revokeAdminRole(String username) {
        int deleted = jdbcTemplate.update("""
                delete from sys_user_role
                where user_id = (select id from sys_user where username = ?)
                  and role_id = (select id from sys_role where role_code = 'ADMIN')
                """, username);
        assertEquals(1, deleted);
    }

    @RestController
    public static class SecurityTestController {

        @GetMapping("/api/security-test/user")
        ApiResponse<Map<String, String>> userApi() {
            return ApiResponse.success(Map.of("scope", "USER"));
        }

        @GetMapping("/admin-api/security-test/admin")
        ApiResponse<Map<String, String>> adminApi() {
            return ApiResponse.success(Map.of("scope", "ADMIN"));
        }

        @PreAuthorize("hasRole('ADMIN')")
        @GetMapping("/api/security-test/admin-method")
        ApiResponse<Map<String, String>> methodAdminApi() {
            return ApiResponse.success(Map.of("scope", "METHOD_ADMIN"));
        }
    }
}
