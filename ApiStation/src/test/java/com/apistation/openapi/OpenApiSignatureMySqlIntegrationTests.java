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
        named = "RUN_MYSQL_OPENAPI_SIGNATURE_INTEGRATION_TEST",
        matches = "(?i)true")
class OpenApiSignatureMySqlIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();
    private static final HexFormat HEX = HexFormat.of();
    private static final String PATH = "/open-api/v1/ping";

    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final JdbcTemplate jdbcTemplate;
    private final MockMvc mockMvc;

    @Autowired
    OpenApiSignatureMySqlIntegrationTests(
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
                () -> "mysql-signature-test-v1");
        registry.add("apistation.openapi.signature.enabled", () -> "true");
        registry.add("apistation.openapi.signature.allowed-clock-skew", () -> "5m");
        registry.add("apistation.openapi.signature.nonce-retention", () -> "15m");
        registry.add("apistation.provider.mock.flow.enabled", () -> "false");
        registry.add("apistation.order.timeout.enabled", () -> "false");
    }

    @Test
    void realMySqlAtomicallyRejectsConcurrentReplayAndCleansFixture() throws Exception {
        Long userId = null;
        String clientId = null;
        try {
            String suffix = UUID.randomUUID().toString().replace("-", "");
            userId = registrationService.register(new RegisterUserCommand(
                    "mysql_sig_" + suffix.substring(0, 16),
                    "StrongPass123!",
                    "MySQL 签名门禁")).id();
            ApiClientSecretIssueResult created = managementService.create(
                    new CreateApiClientCommand(
                            userId,
                            "MySQL 签名门禁客户端",
                            60,
                            null,
                            "127.0.0.1",
                            "mysql-signature-create"));
            clientId = created.client().clientId();

            assertEquals(10, jdbcTemplate.queryForObject(
                    "select count(*) from flyway_schema_history where success = 1",
                    Integer.class));
            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(distinct index_name) from information_schema.statistics
                    where table_schema = database()
                      and table_name = 'biz_idempotency_record'
                      and index_name = 'uk_biz_idempotency_scope_owner_key'
                      and non_unique = 0
                    """, Integer.class));

            String nonce = UUID.randomUUID().toString().replace("-", "");
            SignedHeaders headers = sign(clientId, created.clientSecret(), nonce);
            int workers = 8;
            CountDownLatch ready = new CountDownLatch(workers);
            CountDownLatch start = new CountDownLatch(1);
            List<Integer> statuses = new ArrayList<>();
            try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
                List<Future<Integer>> futures = new ArrayList<>();
                for (int index = 0; index < workers; index++) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return mockMvc.perform(request(headers))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                ready.await();
                start.countDown();
                for (Future<Integer> future : futures) {
                    statuses.add(future.get());
                }
            }

            assertEquals(1, statuses.stream().filter(status -> status == 200).count());
            assertEquals(7, statuses.stream().filter(status -> status == 401).count());
            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(*) from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE'
                      and owner_id = ? and idempotency_key = ?
                    """, Integer.class, clientId, nonce));
            String persisted = jdbcTemplate.queryForObject("""
                    select concat(request_hash, ':', status, ':', response_code)
                    from biz_idempotency_record
                    where scope = 'OPENAPI_SIGNATURE_NONCE'
                      and owner_id = ? and idempotency_key = ?
                    """, String.class, clientId, nonce);
            assertTrue(persisted.matches("[0-9a-f]{64}:SUCCESS:OPENAPI_AUTHENTICATED"));
            assertFalse(persisted.contains(created.clientSecret()));
        } finally {
            cleanup(userId, clientId);
        }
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
        }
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

    private static SignedHeaders sign(
            String clientId,
            String secret,
            String nonce) throws Exception {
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

    private static MockHttpServletRequestBuilder request(SignedHeaders headers) {
        return get(PATH)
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
