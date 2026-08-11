package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@ActiveProfiles("dev")
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(
        named = "RUN_MYSQL_API_CLIENT_IP_WHITELIST_INTEGRATION_TEST",
        matches = "(?i)true")
class ApiClientIpWhitelistMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String PATH = "/open-api/v1/ping";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    ApiClientIpWhitelistMySqlIntegrationTests(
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
                () -> "mysql-ip-whitelist-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlPersistsJsonRejectsSourceBeforeNonceAndSerializesConcurrentUpdates()
            throws Exception {
        Long userId = null;
        String clientId = null;
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "");
            userId = registrationService.register(new RegisterUserCommand(
                    "mysql_wl_" + suffix.substring(0, 16),
                    "StrongPass123!",
                    "MySQL IP whitelist gate")).id();
            ApiClientSecretIssueResult created = managementService.create(
                    new CreateApiClientCommand(
                            userId,
                            "MySQL IP whitelist client",
                            60,
                            null,
                            "127.0.0.1",
                            "mysql-ip-whitelist-create"));
            clientId = created.client().clientId();

            managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                    userId,
                    clientId,
                    0,
                    List.of("2001:DB8::1", "203.0.113.0/24"),
                    "initial source restriction",
                    "127.0.0.1",
                    "mysql-ip-whitelist-update"));

            assertEquals(18, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select json_valid(ip_whitelist_json) from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals(2, jdbcTemplate.queryForObject(
                    "select json_length(ip_whitelist_json) from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals("203.0.113.0/24", jdbcTemplate.queryForObject("""
                    select json_unquote(json_extract(ip_whitelist_json, '$[0]'))
                    from api_client where client_id = ?
                    """, String.class, clientId));
            assertEquals("2001:db8:0:0:0:0:0:1", jdbcTemplate.queryForObject("""
                    select json_unquote(json_extract(ip_whitelist_json, '$[1]'))
                    from api_client where client_id = ?
                    """, String.class, clientId));
            String audit = jdbcTemplate.queryForObject("""
                    select detail_json from sys_operation_log
                    where operator_id = ? and operation = 'API_CLIENT_IP_WHITELIST_UPDATE'
                      and result = 'SUCCESS'
                    """, String.class, userId);
            assertTrue(audit.contains("previousEntryCount"));
            assertTrue(audit.contains("currentEntryCount"));
            assertFalse(audit.contains("203.0.113"));
            assertFalse(audit.contains("2001:db8"));

            String nonce = UUID.randomUUID().toString().replace("-", "");
            SignedHeaders headers = sign(clientId, created.clientSecret(), nonce);
            int deniedStatus = mockMvc.perform(request(headers, "198.51.100.8")
                            .header("X-Forwarded-For", "203.0.113.8"))
                    .andReturn().getResponse().getStatus();
            assertEquals(401, deniedStatus);
            assertEquals(0, nonceCount(clientId, nonce));

            int allowedStatus = mockMvc.perform(request(headers, "203.0.113.8"))
                    .andReturn().getResponse().getStatus();
            assertEquals(200, allowedStatus);
            assertEquals(1, nonceCount(clientId, nonce));

            runConcurrentUpdates(userId, clientId);
            assertEquals(2, jdbcTemplate.queryForObject(
                    "select version from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select json_valid(ip_whitelist_json) from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals(2, jdbcTemplate.queryForObject("""
                    select count(*) from sys_operation_log
                    where operator_id = ? and operation = 'API_CLIENT_IP_WHITELIST_UPDATE'
                      and result = 'SUCCESS'
                    """, Integer.class, userId));
        } finally {
            cleanup(userId, clientId);
        }
        assertClean(userId, clientId);
    }

    private void runConcurrentUpdates(Long userId, String clientId) throws Exception {
        int workers = 8;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<Boolean> winners = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int index = 0; index < workers; index++) {
                int sequence = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                                userId,
                                clientId,
                                1,
                                List.of("198.51.100." + (sequence + 1)),
                                "concurrent restriction " + sequence,
                                "127.0.0.1",
                                "mysql-ip-whitelist-concurrent-" + sequence));
                        return true;
                    } catch (BusinessException exception) {
                        assertEquals(
                                OpenApiErrorCode.API_CLIENT_STATE_CONFLICT,
                                exception.errorCode());
                        return false;
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<Boolean> future : futures) {
                winners.add(future.get());
            }
        }
        assertEquals(1, winners.stream().filter(Boolean::booleanValue).count());
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE'
                  and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private void cleanup(Long userId, String clientId) {
        if (clientId != null) {
            jdbcTemplate.update("""
                    delete from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, clientId);
            jdbcTemplate.update("""
                    delete from api_request_log
                    where api_client_id in (select id from api_client where client_id = ?)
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

    private void assertClean(Long userId, String clientId) {
        if (clientId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from api_client where client_id = ?",
                    Integer.class,
                    clientId));
            assertEquals(0, jdbcTemplate.queryForObject("""
                    select count(*) from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                    """, Integer.class, clientId));
        }
        if (userId != null) {
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from sys_user where id = ?",
                    Integer.class,
                    userId));
            assertEquals(0, jdbcTemplate.queryForObject(
                    "select count(*) from sys_operation_log where operator_id = ?",
                    Integer.class,
                    userId));
        }
    }

    private static SignedHeaders sign(String clientId, String secret, String nonce)
            throws Exception {
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                "GET", PATH, null, new byte[0], timestamp, nonce, clientId).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                clientId,
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static MockHttpServletRequestBuilder request(SignedHeaders headers, String sourceIp) {
        return get(PATH)
                .with(request -> {
                    request.setRemoteAddr(sourceIp);
                    return request;
                })
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                .header("X-Api-Signature", headers.signature());
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record SignedHeaders(
            String clientId,
            String timestamp,
            String nonce,
            String signature) {
    }
}
