package com.apistation.auth;

import com.apistation.auth.internal.application.ChangePasswordCommand;
import com.apistation.auth.internal.application.ChangeUserStatusCommand;
import com.apistation.auth.internal.application.ManagedUserStatus;
import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserPasswordService;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.auth.internal.application.UserStatusService;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(named = "RUN_MYSQL_ACCOUNT_INTEGRATION_TEST", matches = "(?i)true")
class UserAccountManagementMySqlIntegrationTests {

    private final UserRegistrationService registrationService;
    private final UserPasswordService passwordService;
    private final UserStatusService statusService;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    UserAccountManagementMySqlIntegrationTests(
            UserRegistrationService registrationService,
            UserPasswordService passwordService,
            UserStatusService statusService,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.passwordService = passwordService;
        this.statusService = statusService;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    @Transactional
    void passwordStatusAndAuditChangesPersistAgainstRealMySqlAndRollBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String targetUsername = "account_it_" + suffix;
        String operatorUsername = "operator_it_" + suffix;
        String currentPassword = "StrongPass123!";
        String newPassword = "NewStrongPass456!";
        Long targetUserId = registrationService.register(new RegisterUserCommand(
                targetUsername,
                currentPassword,
                "MySQL 账户测试")).id();
        Long operatorUserId = registrationService.register(new RegisterUserCommand(
                operatorUsername,
                currentPassword,
                "MySQL 操作人测试")).id();

        passwordService.changePassword(new ChangePasswordCommand(
                targetUserId,
                currentPassword,
                newPassword));
        String passwordHash = jdbcTemplate.queryForObject(
                "select password_hash from sys_user where id = ?",
                String.class,
                targetUserId);
        assertTrue(passwordEncoder.matches(newPassword, passwordHash));

        statusService.changeStatus(new ChangeUserStatusCommand(
                operatorUserId,
                targetUserId,
                ManagedUserStatus.DISABLED,
                "真实 MySQL 状态测试",
                "127.0.0.1",
                "mysql-audit-disable"));
        assertEquals("DISABLED", jdbcTemplate.queryForObject(
                "select status from sys_user where id = ?",
                String.class,
                targetUserId));
        assertEquals("DISABLED", jdbcTemplate.queryForObject("""
                select json_unquote(json_extract(detail_json, '$.currentStatus'))
                from sys_operation_log
                where operator_id = ? and target_id = ? and trace_id = 'mysql-audit-disable'
                order by id desc
                limit 1
                """, String.class, operatorUserId, targetUserId.toString()));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select json_valid(detail_json)
                from sys_operation_log
                where operator_id = ? and target_id = ? and trace_id = 'mysql-audit-disable'
                order by id desc
                limit 1
                """, Integer.class, operatorUserId, targetUserId.toString()));

        statusService.changeStatus(new ChangeUserStatusCommand(
                operatorUserId,
                targetUserId,
                ManagedUserStatus.ACTIVE,
                "真实 MySQL 状态恢复测试",
                "127.0.0.1",
                "mysql-audit-enable"));
        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "select status from sys_user where id = ?",
                String.class,
                targetUserId));
        assertEquals(2, jdbcTemplate.queryForObject("""
                select count(*)
                from sys_operation_log
                where operator_id = ? and target_id = ? and operation = 'USER_STATUS_CHANGE'
                  and result = 'SUCCESS'
                """, Integer.class, operatorUserId, targetUserId.toString()));
    }
}
