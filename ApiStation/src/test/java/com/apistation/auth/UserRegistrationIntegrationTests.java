package com.apistation.auth;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(scripts = "/sql/auth-registration-schema.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class UserRegistrationIntegrationTests {

    private static final String REGISTRATION_PATH = "/api/auth/register";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    UserRegistrationIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    @Test
    void unauthenticatedUserCanRegisterAndPasswordIsHashed() throws Exception {
        String rawPassword = "StrongPass123!";

        mockMvc.perform(post(REGISTRATION_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "New_User",
                                  "password": "StrongPass123!",
                                  "nickname": "  新用户  "
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"))
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.username").value("new_user"))
                .andExpect(jsonPath("$.data.nickname").value("新用户"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.createdAt").isString())
                .andExpect(content().string(not(containsString(rawPassword))))
                .andExpect(content().string(not(containsString("passwordHash"))));

        Map<String, Object> storedUser = jdbcTemplate.queryForMap(
                "select username, password_hash, user_type, status from sys_user");
        String passwordHash = (String) storedUser.get("password_hash");

        assertEquals("new_user", storedUser.get("username"));
        assertEquals("NORMAL", storedUser.get("user_type"));
        assertEquals("ACTIVE", storedUser.get("status"));
        assertNotEquals(rawPassword, passwordHash);
        assertTrue(passwordHash.startsWith("{bcrypt}"));
        assertTrue(passwordEncoder.matches(rawPassword, passwordHash));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*)
                from sys_user_role ur
                join sys_role r on r.id = ur.role_id
                where ur.user_id = (select id from sys_user where username = 'new_user')
                  and r.role_code = 'USER'
                """, Integer.class));
    }

    @Test
    void normalizedDuplicateUsernameReturnsStableConflict() throws Exception {
        register("Case_User", "StrongPass123!")
                .andExpect(status().isCreated());

        register("case_user", "AnotherPass456!")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("AUTH_USERNAME_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.message").value("用户名已存在"));

        assertEquals(1, jdbcTemplate.queryForObject("select count(*) from sys_user", Integer.class));
    }

    @Test
    void invalidUsernameAndWeakPasswordReturnFieldErrorsWithoutWritingData() throws Exception {
        mockMvc.perform(post(REGISTRATION_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "bad name",
                                  "password": "weak",
                                  "nickname": "test"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("password", "password", "username")));

        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from sys_user", Integer.class));
    }

    @Test
    @WithMockUser
    void csrfIsNotIgnoredForOtherMethodsOnRegistrationPath() throws Exception {
        mockMvc.perform(put(REGISTRATION_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions register(String username, String password)
            throws Exception {
        return mockMvc.perform(post(REGISTRATION_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "username": "%s",
                          "password": "%s"
                        }
                        """.formatted(username, password)));
    }
}
