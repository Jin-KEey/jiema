package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.ApiRateLimitDecision;
import com.apistation.openapi.internal.application.ApiRateLimitUnavailableException;
import com.apistation.openapi.internal.application.ApiRateLimiter;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.traffic.rate-limit-enabled=true",
        "apistation.openapi.traffic.request-log-enabled=true"
})
@AutoConfigureMockMvc
@Import(OpenApiTrafficControlIntegrationTests.TrafficTestConfiguration.class)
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
class OpenApiTrafficControlIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String PING_PATH = "/open-api/v1/ping";
    private static final String FAILURE_PATH = "/open-api/v1/traffic-test/failure";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final TestApiRateLimiter rateLimiter;

    @Autowired
    OpenApiTrafficControlIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            TestApiRateLimiter rateLimiter) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.rateLimiter = rateLimiter;
    }

    @BeforeEach
    void resetRateLimiter() {
        rateLimiter.reset();
    }

    @Test
    void rateLimitIsAtomicPerClientConsumesNonceAndWritesSanitizedLogs() throws Exception {
        Credential first = credential("limit_first", 2);
        Credential second = credential("limit_second", 1);
        String repeatedRequestId = "customer-request-same";

        mockMvc.perform(signed(first, "GET", PING_PATH, "", repeatedRequestId))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Limit", "2"))
                .andExpect(header().string("X-RateLimit-Remaining", "1"));
        mockMvc.perform(signed(first, "GET", PING_PATH, "", repeatedRequestId))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", "0"));

        String sensitiveOrderPath = "/open-api/v1/orders/customer-order-sensitive";
        mockMvc.perform(signed(first, "GET", sensitiveOrderPath, "", repeatedRequestId))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(jsonPath("$.code").value("OPENAPI_RATE_LIMIT_EXCEEDED"))
                .andExpect(content().string(not(containsString("customer-order-sensitive"))))
                .andExpect(content().string(not(containsString(first.secret()))));

        mockMvc.perform(signed(second, "GET", PING_PATH, "", "second-client-request"))
                .andExpect(status().isOk());

        assertEquals(4, nonceCount());
        assertEquals(4, requestLogCount());
        assertEquals(3, codeCount("COMMON_SUCCESS"));
        assertEquals(1, codeCount("OPENAPI_RATE_LIMIT_EXCEEDED"));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from api_request_log
                 where api_client_id = ? and request_path = '/open-api/v1/orders/{orderNo}'
                   and http_status = 429 and success = false
                """, Integer.class, first.apiClientId()));
        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(*) from api_request_log
                 where api_client_id = ? and request_id = ?
                """, Integer.class, first.apiClientId(), repeatedRequestId));
        assertEquals(3, jdbcTemplate.queryForObject("""
                select count(distinct trace_id) from api_request_log where api_client_id = ?
                """, Integer.class, first.apiClientId()));
        assertEquals(4, jdbcTemplate.queryForObject("""
                select count(*) from api_request_log
                 where length(request_hash) = 64 and idempotency_key is null
                """, Integer.class));
        String persisted = jdbcTemplate.queryForObject("""
                select concat(trace_id, request_id, http_method, request_path,
                              coalesce(client_ip, ''), business_code, request_hash)
                  from api_request_log where api_client_id = ? and http_status = 429
                """, String.class, first.apiClientId());
        assertNotNull(persisted);
        assertFalse(persisted.contains(first.secret()));
        assertFalse(persisted.contains("customer-order-sensitive"));
    }

    @Test
    void invalidAuthenticationNeverInvokesRateLimiterOrCreatesRequestLog() throws Exception {
        Credential credential = credential("invalid_auth", 2);
        MockHttpServletRequestBuilder request = signed(
                credential, "GET", PING_PATH, "", "invalid-auth-request");
        request.header("X-Api-Signature", "0".repeat(64));

        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));

        assertEquals(0, rateLimiter.calls());
        assertEquals(0, nonceCount());
        assertEquals(0, requestLogCount());
    }

    @Test
    void businessNotFoundAndInternalErrorAreLoggedWithStableCodes() throws Exception {
        Credential credential = credential("business_codes", 5);

        mockMvc.perform(signed(
                        credential, "GET", "/open-api/v1/not-found", "", "missing-request"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"));
        mockMvc.perform(signed(
                        credential, "GET", FAILURE_PATH, "", "failure-request"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(1, codeCount("COMMON_RESOURCE_NOT_FOUND"));
        assertEquals(1, codeCount("COMMON_INTERNAL_ERROR"));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from api_request_log
                 where request_path = '/open-api/unmatched' and http_status = 404
                """, Integer.class));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from api_request_log
                 where request_path = '/open-api/v1/traffic-test/failure'
                   and http_status = 500 and success = false
                """, Integer.class));
    }

    @Test
    void unavailableLimiterFailsClosedIsLoggedAndReplayDoesNotCreateSecondLog() throws Exception {
        Credential credential = credential("unavailable", 5);
        rateLimiter.fail();
        SignedRequest request = signedRequest(
                credential, "GET", PING_PATH, "", "unavailable-request");

        mockMvc.perform(request.builder())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("OPENAPI_RATE_LIMIT_UNAVAILABLE"));
        rateLimiter.recover();
        mockMvc.perform(request.builder())
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));

        assertEquals(1, nonceCount());
        assertEquals(1, requestLogCount());
        assertEquals(1, codeCount("OPENAPI_RATE_LIMIT_UNAVAILABLE"));
    }

    @Test
    void requestLogFailureCannotRollBackAuthenticatedBusinessResponse() throws Exception {
        Credential credential = credential("log_failure", 5);
        jdbcTemplate.execute("drop table api_request_log");

        mockMvc.perform(signed(
                        credential, "GET", PING_PATH, "", "log-failure-request"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OK"));

        assertEquals(1, nonceCount());
        assertEquals(1, rateLimiter.calls());
    }

    private Credential credential(String marker, int limit) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Long userId = registrationService.register(new RegisterUserCommand(
                "traffic_" + marker + "_" + suffix,
                "StrongPass123!",
                "流量控制测试")).id();
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "流量控制测试客户端",
                limit,
                null,
                "127.0.0.1",
                "traffic-create-" + marker));
        Long apiClientId = jdbcTemplate.queryForObject(
                "select id from api_client where client_id = ?",
                Long.class,
                created.client().clientId());
        return new Credential(
                apiClientId, userId, created.client().clientId(), created.clientSecret());
    }

    private MockHttpServletRequestBuilder signed(
            Credential credential,
            String method,
            String path,
            String body,
            String requestId) throws Exception {
        return signedRequest(credential, method, path, body, requestId).builder();
    }

    private SignedRequest signedRequest(
            Credential credential,
            String method,
            String path,
            String body,
            String requestId) throws Exception {
        String nonce = UUID.randomUUID().toString().replace("-", "");
        String timestamp = Long.toString(Instant.now().getEpochSecond());
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                method, path, null, bodyBytes, timestamp, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedRequest(
                method,
                path,
                bodyBytes,
                requestId,
                credential.clientId(),
                timestamp,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private int nonceCount() {
        return jdbcTemplate.queryForObject(
                "select count(*) from biz_idempotency_record", Integer.class);
    }

    private int requestLogCount() {
        return jdbcTemplate.queryForObject(
                "select count(*) from api_request_log", Integer.class);
    }

    private int codeCount(String code) {
        return jdbcTemplate.queryForObject(
                "select count(*) from api_request_log where business_code = ?",
                Integer.class,
                code);
    }

    private record Credential(Long apiClientId, Long userId, String clientId, String secret) {
    }

    private record SignedRequest(
            String method,
            String path,
            byte[] body,
            String requestId,
            String clientId,
            String timestamp,
            String nonce,
            String signature) {

        MockHttpServletRequestBuilder builder() {
            return org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .request(HttpMethod.valueOf(method), URI.create(path))
                    .content(body)
                    .header("X-Request-Id", requestId)
                    .header("X-Api-Client-Id", clientId)
                    .header("X-Api-Timestamp", timestamp)
                    .header("X-Api-Nonce", nonce)
                    .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM)
                    .header("X-Api-Signature", signature);
        }
    }

    static final class TestApiRateLimiter implements ApiRateLimiter {

        private final Map<Long, AtomicInteger> counts = new ConcurrentHashMap<>();
        private final AtomicInteger calls = new AtomicInteger();
        private volatile boolean unavailable;

        @Override
        public ApiRateLimitDecision acquire(Long apiClientId, int limitPerMinute) {
            calls.incrementAndGet();
            if (unavailable) {
                throw new ApiRateLimitUnavailableException(new IllegalStateException("test unavailable"));
            }
            int current = counts.computeIfAbsent(apiClientId, ignored -> new AtomicInteger())
                    .incrementAndGet();
            return new ApiRateLimitDecision(
                    current <= limitPerMinute,
                    limitPerMinute,
                    Math.max(0, limitPerMinute - current),
                    60);
        }

        int calls() {
            return calls.get();
        }

        void fail() {
            unavailable = true;
        }

        void recover() {
            unavailable = false;
        }

        void reset() {
            counts.clear();
            calls.set(0);
            unavailable = false;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TrafficTestConfiguration {

        @Bean
        @Primary
        TestApiRateLimiter testApiRateLimiter() {
            return new TestApiRateLimiter();
        }

        @Bean
        TrafficFailureController trafficFailureController() {
            return new TrafficFailureController();
        }
    }

    @RestController
    @RequestMapping("/open-api/v1/traffic-test")
    static class TrafficFailureController {

        @GetMapping("/failure")
        Map<String, String> fail() {
            throw new IllegalStateException("intentional traffic logging test failure");
        }
    }
}
