package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_OPENAPI_REQUEST_LOG_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiRequestLogMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String PING_PATH = "/open-api/v1/ping";
    private static final String MISSING_PATH = "/open-api/v1/request-log-missing";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiRequestLogMySqlIntegrationTests(
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            JdbcTemplate jdbcTemplate,
            MockMvc mockMvc) {
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.jdbcTemplate = jdbcTemplate;
        this.mockMvc = mockMvc;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.openapi.client-secret-protection.enabled", () -> "true");
        registry.add("apistation.openapi.client-secret-protection.active-encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.openapi.client-secret-protection.active-key-version",
                () -> "mysql-request-log-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.traffic.rate-limit-enabled", () -> "false");
        registry.add("apistation.openapi.traffic.request-log-enabled", () -> "true");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlPersistsSanitizedCompletedRequestLogsAndCleansFixtures() throws Exception {
        Long userId = null;
        Long apiClientId = null;
        String clientId = null;
        String requestId = "mysql-request-log-reused";
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "");
            userId = registrationService.register(new RegisterUserCommand(
                    "mysql_request_log_" + suffix.substring(0, 12),
                    "StrongPass123!",
                    "MySQL 调用日志门禁")).id();
            ApiClientSecretIssueResult created = managementService.create(
                    new CreateApiClientCommand(
                            userId,
                            "MySQL 调用日志门禁客户端",
                            60,
                            null,
                            "127.0.0.1",
                            "mysql-request-log-create"));
            clientId = created.client().clientId();
            apiClientId = jdbcTemplate.queryForObject(
                    "select id from api_client where client_id = ?", Long.class, clientId);

            assertEquals(18, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));
            assertEquals(6, jdbcTemplate.queryForObject("""
                    select count(*) from information_schema.columns
                     where table_schema = database() and table_name = 'api_request_log'
                       and column_name in ('trace_id', 'api_client_id', 'user_id',
                                           'business_code', 'request_hash', 'duration_ms')
                    """, Integer.class));
            assertEquals(5, jdbcTemplate.queryForObject("""
                    select count(distinct index_name) from information_schema.statistics
                     where table_schema = database() and table_name = 'api_request_log'
                       and index_name in ('uk_api_request_trace', 'idx_api_request_client_time',
                                          'idx_api_request_user_time', 'idx_api_request_path_time',
                                          'idx_api_request_success_time')
                    """, Integer.class));

            mockMvc.perform(signedGet(
                            clientId, created.clientSecret(), PING_PATH, requestId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("COMMON_SUCCESS"));
            mockMvc.perform(signedGet(
                            clientId, created.clientSecret(), PING_PATH, requestId))
                    .andExpect(status().isOk());
            mockMvc.perform(signedGet(
                            clientId, created.clientSecret(), MISSING_PATH, "missing-request"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"));

            assertEquals(3, jdbcTemplate.queryForObject(
                    "select count(*) from api_request_log where api_client_id = ?",
                    Integer.class, apiClientId));
            assertEquals(3, jdbcTemplate.queryForObject("""
                    select count(distinct trace_id) from api_request_log where api_client_id = ?
                    """, Integer.class, apiClientId));
            assertEquals(2, jdbcTemplate.queryForObject("""
                    select count(*) from api_request_log
                     where api_client_id = ? and request_id = ?
                    """, Integer.class, apiClientId, requestId));
            assertEquals(2, jdbcTemplate.queryForObject("""
                    select count(*) from api_request_log
                     where api_client_id = ? and request_path = '/open-api/v1/ping'
                       and http_status = 200 and business_code = 'COMMON_SUCCESS'
                       and success = b'1'
                    """, Integer.class, apiClientId));
            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(*) from api_request_log
                     where api_client_id = ? and request_path = '/open-api/unmatched'
                       and http_status = 404 and business_code = 'COMMON_RESOURCE_NOT_FOUND'
                       and success = b'0'
                    """, Integer.class, apiClientId));
            assertEquals(3, jdbcTemplate.queryForObject("""
                    select count(*) from api_request_log
                     where api_client_id = ? and user_id = ? and http_method = 'GET'
                       and client_ip = '127.0.0.1' and idempotency_key is null
                       and length(request_hash) = 64 and duration_ms >= 0
                    """, Integer.class, apiClientId, userId));
            String persisted = jdbcTemplate.queryForObject("""
                    select group_concat(concat(trace_id, request_id, http_method, request_path,
                                               client_ip, business_code, request_hash)
                                        separator '|')
                      from api_request_log where api_client_id = ?
                    """, String.class, apiClientId);
            assertNotNull(persisted);
            assertFalse(persisted.contains(created.clientSecret()));
            assertFalse(persisted.contains("X-Api-Signature"));
            assertFalse(persisted.contains("Authorization"));
            assertFalse(persisted.contains(MISSING_PATH));
            assertTrue(persisted.contains("/open-api/unmatched"));
        } finally {
            cleanup(userId, clientId);
        }

        if (apiClientId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from api_request_log where api_client_id = ?",
                    Integer.class, apiClientId));
        }
        if (clientId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from api_client where client_id = ?",
                    Integer.class, clientId));
            assertEquals(0, jdbcTemplate.queryForObject("""
                    select count(*) from biz_idempotency_record
                     where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, Integer.class, clientId));
        }
        if (userId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from sys_user where id = ?", Integer.class, userId));
        }
    }

    private void cleanup(Long userId, String clientId) {
        if (clientId != null) {
            jdbcTemplate.update("""
                    delete from api_request_log
                     where api_client_id in (select id from api_client where client_id = ?)
                    """, clientId);
            jdbcTemplate.update("""
                    delete from biz_idempotency_record
                     where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, clientId);
            jdbcTemplate.update("delete from api_client where client_id = ?", clientId);
        }
        if (userId != null) {
            jdbcTemplate.update("delete from sys_operation_log where operator_id = ?", userId);
            jdbcTemplate.update("delete from sys_login_log where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user_role where user_id = ?", userId);
            jdbcTemplate.update("delete from sys_user where id = ?", userId);
        }
    }

    private static MockHttpServletRequestBuilder signedGet(
            String clientId,
            String secret,
            String path,
            String requestId) throws Exception {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "GET", path, null, new byte[0], timestamp, nonce, clientId).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HEX.formatHex(
                mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        return get(path)
                .header("X-Request-Id", requestId)
                .header("X-Api-Client-Id", clientId)
                .header("X-Api-Timestamp", timestamp)
                .header("X-Api-Nonce", nonce)
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", signature);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
