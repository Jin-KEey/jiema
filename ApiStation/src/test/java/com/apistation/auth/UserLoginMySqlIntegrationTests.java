package com.apistation.auth;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.auth.internal.application.LoginCommand;
import com.apistation.auth.internal.application.LoginMetadata;
import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserLoginService;
import com.apistation.auth.internal.application.UserRegistrationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_LOGIN_INTEGRATION_TEST", matches = "(?i)true")
class UserLoginMySqlIntegrationTests {

    private final UserRegistrationService userRegistrationService;
    private final UserLoginService userLoginService;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    UserLoginMySqlIntegrationTests(
            UserRegistrationService userRegistrationService,
            UserLoginService userLoginService,
            JdbcTemplate jdbcTemplate) {
        this.userRegistrationService = userRegistrationService;
        this.userLoginService = userLoginService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void loginUpdatesRealMySqlAuditAndRollsBackAfterTest() {
        String username = "login_it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 18);
        String password = "StrongPass123!";
        Long userId = userRegistrationService.register(new RegisterUserCommand(
                username,
                password,
                "MySQL 登录测试")).id();

        AuthenticatedUser authenticatedUser = userLoginService.login(
                new LoginCommand(username, password),
                new LoginMetadata("127.0.0.1", "ApiStation-Test", "mysql-login-test"));

        assertEquals(userId, authenticatedUser.id());
        assertTrue(authenticatedUser.roles().contains("USER"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_user where id = ? and last_login_at is not null and last_login_ip = '127.0.0.1'",
                Integer.class,
                userId));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sys_login_log where user_id = ? and result = 'SUCCESS' and trace_id = 'mysql-login-test'",
                Integer.class,
                userId));
    }
}
