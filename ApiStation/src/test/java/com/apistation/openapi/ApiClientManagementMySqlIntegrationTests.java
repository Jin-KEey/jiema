package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientQueryService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.DisableApiClientCommand;
import com.apistation.openapi.internal.application.ResetApiClientSecretCommand;
import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_API_CLIENT_INTEGRATION_TEST",
        matches = "(?i)true")
class ApiClientManagementMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final ApiClientQueryService queryService;
    private final ApiClientSecretCipher secretCipher;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    ApiClientManagementMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            ApiClientQueryService queryService,
            ApiClientSecretCipher secretCipher,
            PasswordEncoder passwordEncoder,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.queryService = queryService;
        this.secretCipher = secretCipher;
        this.passwordEncoder = passwordEncoder;
        this.jdbcTemplate = jdbcTemplate;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version",
                () -> "mysql-test-v1");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
    }

    @Test
    @Transactional
    void apiClientSecretLifecyclePersistsEncryptedAgainstRealMySqlAndRollsBack() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Long userId = registrationService.register(new RegisterUserCommand(
                "api_client_it_" + suffix.substring(0, 16),
                "StrongPass123!",
                "MySQL API 客户端测试")).id();

        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "MySQL 客户端",
                120,
                null,
                "127.0.0.1",
                "mysql-api-client-create"));
        String clientId = created.client().clientId();
        String originalSecret = created.clientSecret();
        String originalHash = stored("secret_hash", clientId);
        String originalCiphertext = stored("secret_ciphertext", clientId);
        String keyVersion = stored("secret_key_version", clientId);

            assertEquals(10, jdbcTemplate.queryForObject(
                "select count(*) from flyway_schema_history where success = 1",
                Integer.class));
        assertTrue(originalCiphertext.startsWith("v1:"));
        assertFalse(originalCiphertext.contains(originalSecret));
        assertTrue(passwordEncoder.matches(originalSecret, originalHash));
        assertEquals(ApiClientStatus.ACTIVE, queryService.get(userId, clientId).status());
        assertEquals(0, created.client().version());
        char[] decryptedOriginal = secretCipher.decrypt(
                clientId,
                userId,
                new ProtectedApiClientSecret(originalCiphertext, keyVersion));
        try {
            assertArrayEquals(originalSecret.toCharArray(), decryptedOriginal);
        } finally {
            Arrays.fill(decryptedOriginal, '\0');
        }

        ApiClientSecretIssueResult rotated = managementService.resetSecret(
                new ResetApiClientSecretCommand(
                        userId,
                        clientId,
                        created.client().version(),
                        null,
                        "真实 MySQL 轮换",
                        "127.0.0.1",
                        "mysql-api-client-reset"));
        String rotatedHash = stored("secret_hash", clientId);
        String rotatedCiphertext = stored("secret_ciphertext", clientId);
        assertEquals(1, rotated.client().version());
        assertNotEquals(originalSecret, rotated.clientSecret());
        assertNotEquals(originalHash, rotatedHash);
        assertNotEquals(originalCiphertext, rotatedCiphertext);
        assertFalse(passwordEncoder.matches(originalSecret, rotatedHash));
        assertTrue(passwordEncoder.matches(rotated.clientSecret(), rotatedHash));
        char[] decryptedRotated = secretCipher.decrypt(
                clientId,
                userId,
                new ProtectedApiClientSecret(rotatedCiphertext, stored("secret_key_version", clientId)));
        try {
            assertArrayEquals(rotated.clientSecret().toCharArray(), decryptedRotated);
        } finally {
            Arrays.fill(decryptedRotated, '\0');
        }

        var disabled = managementService.disable(new DisableApiClientCommand(
                userId,
                clientId,
                rotated.client().version(),
                "真实 MySQL 停用",
                "127.0.0.1",
                "mysql-api-client-disable"));
        assertEquals(ApiClientStatus.DISABLED, disabled.status());
        assertEquals(2, disabled.version());
        assertEquals("DISABLED", stored("status", clientId));
        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and target_type = 'API_CLIENT' and result = 'SUCCESS'
                  and operation in ('API_CLIENT_CREATE', 'API_CLIENT_SECRET_RESET', 'API_CLIENT_DISABLE')
                """, Integer.class, userId));
        assertEquals(0, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and (
                    detail_json like concat('%', ?, '%')
                    or detail_json like concat('%', ?, '%'))
                """, Integer.class, userId, originalSecret, rotated.clientSecret()));
    }

    private String stored(String column, String clientId) {
        if (!column.matches("secret_hash|secret_ciphertext|secret_key_version|status")) {
            throw new IllegalArgumentException("unsupported test column");
        }
        return jdbcTemplate.queryForObject(
                "select " + column + " from api_client where client_id = ?",
                String.class,
                clientId);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
