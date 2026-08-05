package com.apistation.auth;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.RegisterUserResult;
import com.apistation.auth.internal.application.UserRegistrationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_REGISTRATION_INTEGRATION_TEST", matches = "(?i)true")
class UserRegistrationMySqlIntegrationTests {

    private final UserRegistrationService userRegistrationService;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    UserRegistrationMySqlIntegrationTests(
            UserRegistrationService userRegistrationService,
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder) {
        this.userRegistrationService = userRegistrationService;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
    }

    @Test
    @Transactional
    void registrationPersistsAgainstRealMySqlAndRollsBackAfterTest() {
        String username = "it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        String rawPassword = "StrongPass123!";

        RegisterUserResult result = userRegistrationService.register(new RegisterUserCommand(
                username,
                rawPassword,
                "MySQL 集成测试"));
        String passwordHash = jdbcTemplate.queryForObject(
                "select password_hash from sys_user where id = ?",
                String.class,
                result.id());

        assertEquals(username, result.username());
        assertEquals("ACTIVE", result.status());
        assertNotEquals(rawPassword, passwordHash);
        assertTrue(passwordHash.startsWith("{bcrypt}"));
        assertTrue(passwordEncoder.matches(rawPassword, passwordHash));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*)
                from sys_user_role ur
                join sys_role r on r.id = ur.role_id
                where ur.user_id = ? and r.role_code = 'USER'
                """, Integer.class, result.id()));
    }
}
