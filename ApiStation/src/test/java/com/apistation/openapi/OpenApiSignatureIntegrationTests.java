package com.apistation.openapi;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.OpenApiRequestCanonicalizer;
import com.apistation.openapi.internal.application.ResetApiClientSecretCommand;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import com.apistation.openapi.internal.domain.ApiRequestNonceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "apistation.openapi.signature.enabled=true",
        "apistation.openapi.signature.allowed-clock-skew=5m",
        "apistation.openapi.signature.nonce-retention=15m",
        "apistation.openapi.signature.max-body-bytes=64"
})
@AutoConfigureMockMvc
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
class OpenApiSignatureIntegrationTests {

    private static final HexFormat HEX = HexFormat.of();
    private static final String PATH = "/open-api/v1/ping";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final UserRegistrationService registrationService;
    private final ApiClientManagementService managementService;
    private final ApiRequestNonceRepository nonceRepository;

    @Autowired
    OpenApiSignatureIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            UserRegistrationService registrationService,
            ApiClientManagementService managementService,
            ApiRequestNonceRepository nonceRepository) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.registrationService = registrationService;
        this.managementService = managementService;
        this.nonceRepository = nonceRepository;
    }

    @Test
    void validSignatureAuthenticatesPersistsNonceAndNeverReturnsSecret() throws Exception {
        Credential credential = credential("valid");
        SignedHeaders headers = sign(credential, PATH, null, new byte[0], now(), nonce());

        mockMvc.perform(request(PATH, new byte[0], headers))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.clientId").value(credential.clientId()))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(content().string(not(containsString(credential.secret()))));

        assertEquals(1, nonceCount(credential.clientId(), headers.nonce()));
        assertNotNull(jdbcTemplate.queryForObject(
                "select last_used_at from api_client where client_id = ?",
                LocalDateTime.class,
                credential.clientId()));
        String requestHash = jdbcTemplate.queryForObject("""
                select request_hash from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ? and idempotency_key = ?
                """, String.class, credential.clientId(), headers.nonce());
        assertEquals(64, requestHash.length());
        assertTrue(!requestHash.contains(credential.secret()));
    }

    @Test
    void replayAndConcurrentReplayAllowExactlyOneRequest() throws Exception {
        Credential sequential = credential("replay");
        SignedHeaders sequentialHeaders = sign(
                sequential, PATH, null, new byte[0], now(), nonce());
        mockMvc.perform(request(PATH, new byte[0], sequentialHeaders))
                .andExpect(status().isOk());
        mockMvc.perform(request(PATH, new byte[0], sequentialHeaders))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
        assertEquals(1, nonceCount(sequential.clientId(), sequentialHeaders.nonce()));

        Credential concurrent = credential("concurrent");
        SignedHeaders concurrentHeaders = sign(
                concurrent, PATH, null, new byte[0], now(), nonce());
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
                    return mockMvc.perform(request(PATH, new byte[0], concurrentHeaders))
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
        assertEquals(1, nonceCount(concurrent.clientId(), concurrentHeaders.nonce()));
    }

    @Test
    void rejectsUnsignedWebsiteSessionTamperingAndOutOfWindowTimestampsUniformly() throws Exception {
        Credential credential = credential("reject");
        assertAuthenticationFailed(get(PATH));
        assertAuthenticationFailed(get(PATH).with(
                SecurityMockMvcRequestPostProcessors.user("website-user").roles("USER")));

        SignedHeaders valid = sign(credential, PATH, null, new byte[0], now(), nonce());
        assertAuthenticationFailed(request(PATH, new byte[0], valid.withSignature("0".repeat(64))));
        assertAuthenticationFailed(request(
                "/open-api/v1/missing", new byte[0], valid));
        assertAuthenticationFailed(request(
                PATH + "?a=changed", new byte[0], valid));
        assertAuthenticationFailed(request(PATH, new byte[0], valid)
                .header("X-Api-Nonce", valid.nonce()));

        byte[] signedBody = "signed".getBytes(StandardCharsets.UTF_8);
        SignedHeaders bodyHeaders = sign(credential, PATH, null, signedBody, now(), nonce());
        assertAuthenticationFailed(request(
                PATH, "changed".getBytes(StandardCharsets.UTF_8), bodyHeaders));

        long past = Instant.now().minusSeconds(301).getEpochSecond();
        assertAuthenticationFailed(request(
                PATH, new byte[0], sign(credential, PATH, null, new byte[0], past, nonce())));
        long future = Instant.now().plusSeconds(301).getEpochSecond();
        assertAuthenticationFailed(request(
                PATH, new byte[0], sign(credential, PATH, null, new byte[0], future, nonce())));
    }

    @Test
    void everySignatureHeaderIsSingleRequiredAndStrictlyValidatedBeforeNonceReservation()
            throws Exception {
        Credential credential = credential("header_matrix");
        List<String> headerNames = List.of(
                "X-Api-Client-Id",
                "X-Api-Timestamp",
                "X-Api-Nonce",
                "X-Api-Signature-Version",
                "X-Api-Signature");

        for (String headerName : headerNames) {
            SignedHeaders headers = sign(
                    credential, PATH, null, new byte[0], now(), nonce());
            assertAuthenticationFailed(requestWithoutHeader(PATH, new byte[0], headers, headerName));
        }

        SignedHeaders duplicate = sign(
                credential, PATH, null, new byte[0], now(), nonce());
        assertAuthenticationFailed(request(PATH, new byte[0], duplicate)
                .header("X-Api-Client-Id", duplicate.clientId()));
        assertAuthenticationFailed(request(PATH, new byte[0], duplicate)
                .header("X-Api-Timestamp", duplicate.timestamp()));
        assertAuthenticationFailed(request(PATH, new byte[0], duplicate)
                .header("X-Api-Nonce", duplicate.nonce()));
        assertAuthenticationFailed(request(PATH, new byte[0], duplicate)
                .header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM));
        assertAuthenticationFailed(request(PATH, new byte[0], duplicate)
                .header("X-Api-Signature", duplicate.signature()));

        SignedHeaders malformed = sign(
                credential, PATH, null, new byte[0], now(), nonce());
        assertAuthenticationFailed(request(
                PATH, new byte[0], malformed.withClientId("unknown-client-id")));
        assertAuthenticationFailed(request(
                PATH, new byte[0], malformed.withTimestamp("not-an-epoch-second")));
        assertAuthenticationFailed(request(
                PATH, new byte[0], malformed.withNonce("bad nonce")));
        assertAuthenticationFailed(request(
                "GET", PATH, new byte[0], malformed, "AS-HMAC-SHA256-V2"));
        assertAuthenticationFailed(request(
                PATH, new byte[0], malformed.withSignature("ABCDEF")));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from biz_idempotency_record",
                Integer.class));
    }

    @Test
    void authenticatedRequestsKeepUnifiedMvcErrorCodesForBodyMethodAndMediaFailures()
            throws Exception {
        Credential credential = credential("mvc_errors");

        SignedHeaders methodHeaders = sign(
                credential, "PUT", PATH, null, new byte[0], now(), nonce());
        mockMvc.perform(request("PUT", PATH, new byte[0], methodHeaders,
                        OpenApiRequestCanonicalizer.ALGORITHM))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMON_METHOD_NOT_ALLOWED"));

        String ordersPath = "/open-api/v1/orders";
        byte[] plainBody = "skuCode=test".getBytes(StandardCharsets.UTF_8);
        SignedHeaders mediaHeaders = sign(
                credential, "POST", ordersPath, null, plainBody, now(), nonce());
        mockMvc.perform(request("POST", ordersPath, plainBody, mediaHeaders,
                        OpenApiRequestCanonicalizer.ALGORITHM)
                        .contentType(MediaType.TEXT_PLAIN))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMON_UNSUPPORTED_MEDIA_TYPE"));

        byte[] malformedBody = "{".getBytes(StandardCharsets.UTF_8);
        SignedHeaders bodyHeaders = sign(
                credential, "POST", ordersPath, null, malformedBody, now(), nonce());
        mockMvc.perform(request("POST", ordersPath, malformedBody, bodyHeaders,
                        OpenApiRequestCanonicalizer.ALGORITHM)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));

        assertEquals(1, nonceCount(credential.clientId(), methodHeaders.nonce()));
        assertEquals(1, nonceCount(credential.clientId(), mediaHeaders.nonce()));
        assertEquals(1, nonceCount(credential.clientId(), bodyHeaders.nonce()));
    }

    @Test
    void canonicalQueryWorksAndOversizedBodyIsRejectedBeforeAuthentication() throws Exception {
        Credential credential = credential("query");
        String rawQuery = "z=%E4%B8%AD%E6%96%87&a=hello+world&a=first";
        SignedHeaders headers = sign(
                credential, PATH, rawQuery, new byte[0], now(), nonce());
        mockMvc.perform(request(PATH + "?" + rawQuery, new byte[0], headers))
                .andExpect(status().isOk());

        mockMvc.perform(get(PATH).content("x".repeat(65)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("OPENAPI_REQUEST_TOO_LARGE"));
    }

    @Test
    void disabledExpiredLegacyAndRotatedCredentialsCannotAuthenticate() throws Exception {
        Credential disabled = credential("disabled");
        jdbcTemplate.update(
                "update api_client set status = 'DISABLED' where client_id = ?",
                disabled.clientId());
        assertAuthenticationFailed(request(PATH, new byte[0],
                sign(disabled, PATH, null, new byte[0], now(), nonce())));

        Credential expired = credential("expired");
        jdbcTemplate.update(
                "update api_client set expires_at = ? where client_id = ?",
                LocalDateTime.now().minusSeconds(1), expired.clientId());
        assertAuthenticationFailed(request(PATH, new byte[0],
                sign(expired, PATH, null, new byte[0], now(), nonce())));

        Credential legacy = credential("legacy");
        jdbcTemplate.update("""
                update api_client set secret_ciphertext = null, secret_key_version = null
                where client_id = ?
                """, legacy.clientId());
        assertAuthenticationFailed(request(PATH, new byte[0],
                sign(legacy, PATH, null, new byte[0], now(), nonce())));

        Credential rotated = credential("rotated");
        SignedHeaders oldSignature = sign(
                rotated, PATH, null, new byte[0], now(), nonce());
        managementService.resetSecret(new ResetApiClientSecretCommand(
                rotated.userId(), rotated.clientId(), 0, null,
                "测试轮换", "127.0.0.1", "signature-rotation"));
        assertAuthenticationFailed(request(PATH, new byte[0], oldSignature));

        Credential unknownKey = credential("unknown_key");
        jdbcTemplate.update("""
                update api_client set secret_key_version = 'missing-test-version'
                where client_id = ?
                """, unknownKey.clientId());
        assertAuthenticationFailed(request(PATH, new byte[0],
                sign(unknownKey, PATH, null, new byte[0], now(), nonce())));
    }

    @Test
    void nonceScopeIsPerClientAndOneClientsSecretCannotAuthenticateAnother() throws Exception {
        Credential first = credential("isolation_first");
        Credential second = credential("isolation_second");
        String sharedNonce = nonce();

        mockMvc.perform(request(PATH, new byte[0],
                        sign(first, PATH, null, new byte[0], now(), sharedNonce)))
                .andExpect(status().isOk());
        mockMvc.perform(request(PATH, new byte[0],
                        sign(second, PATH, null, new byte[0], now(), sharedNonce)))
                .andExpect(status().isOk());
        assertEquals(2, jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE' and idempotency_key = ?
                """, Integer.class, sharedNonce));

        Credential forged = new Credential(first.userId(), first.clientId(), second.secret());
        assertAuthenticationFailed(request(PATH, new byte[0],
                sign(forged, PATH, null, new byte[0], now(), nonce())));
    }

    @Test
    void ipWhitelistUsesRemoteAddressIgnoresForwardingHeadersAndDoesNotConsumeDeniedNonce()
            throws Exception {
        Credential credential = credential("ip_whitelist");
        managementService.updateIpWhitelist(new UpdateApiClientIpWhitelistCommand(
                credential.userId(),
                credential.clientId(),
                0,
                List.of("203.0.113.0/24", "2001:db8::1"),
                "signature source restriction",
                "127.0.0.1",
                "signature-whitelist"));
        SignedHeaders ipv4Headers = sign(credential, PATH, null, new byte[0], now(), nonce());

        assertAuthenticationFailed(request(PATH, new byte[0], ipv4Headers)
                .with(request -> {
                    request.setRemoteAddr("198.51.100.8");
                    return request;
                })
                .header("X-Forwarded-For", "203.0.113.8")
                .header("Forwarded", "for=203.0.113.8"));
        assertEquals(0, nonceCount(credential.clientId(), ipv4Headers.nonce()));

        mockMvc.perform(request(PATH, new byte[0], ipv4Headers)
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.8");
                            return request;
                        }))
                .andExpect(status().isOk());
        assertEquals(1, nonceCount(credential.clientId(), ipv4Headers.nonce()));

        SignedHeaders ipv6Headers = sign(credential, PATH, null, new byte[0], now(), nonce());
        mockMvc.perform(request(PATH, new byte[0], ipv6Headers)
                        .with(request -> {
                            request.setRemoteAddr("2001:db8::1");
                            return request;
                        }))
                .andExpect(status().isOk());
    }

    @Test
    void invalidPersistedWhitelistFailsClosedWithoutNonceReservation() throws Exception {
        Credential credential = credential("invalid_whitelist");
        jdbcTemplate.update(
                "update api_client set ip_whitelist_json = ? where client_id = ?",
                "[\"not-an-address\"]",
                credential.clientId());
        SignedHeaders headers = sign(credential, PATH, null, new byte[0], now(), nonce());

        assertAuthenticationFailed(request(PATH, new byte[0], headers));
        assertEquals(0, nonceCount(credential.clientId(), headers.nonce()));
    }

    @Test
    void nonceDependencyFailureIsFailClosedAndUsesGenericUnavailableResponse() throws Exception {
        Credential credential = credential("dependency");
        SignedHeaders headers = sign(credential, PATH, null, new byte[0], now(), nonce());
        jdbcTemplate.execute("drop table biz_idempotency_record");

        mockMvc.perform(request(PATH, new byte[0], headers))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_UNAVAILABLE"))
                .andExpect(content().string(not(containsString(credential.clientId()))))
                .andExpect(content().string(not(containsString(credential.secret()))));
    }

    @Test
    void expiredNonceCleanupIsBoundedAndDoesNotDeleteUnexpiredRecords() {
        Credential credential = credential("cleanup");
        LocalDateTime now = LocalDateTime.now();
        insertNonce(credential.clientId(), "expired_nonce_0001", "a".repeat(64), now.minusSeconds(2));
        insertNonce(credential.clientId(), "expired_nonce_0002", "b".repeat(64), now.minusSeconds(1));
        insertNonce(credential.clientId(), "future_nonce_00001", "c".repeat(64), now.plusMinutes(10));

        assertEquals(1, nonceRepository.cleanupExpired(now, 1));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ? and expires_at <= ?
                """, Integer.class, credential.clientId(), now));
        assertEquals(1, nonceRepository.cleanupExpired(now, 10));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ?
                """, Integer.class, credential.clientId()));
    }

    private Credential credential(String marker) {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Long userId = registrationService.register(new RegisterUserCommand(
                "sig_" + marker + "_" + suffix,
                "StrongPass123!",
                "签名测试")).id();
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                userId,
                "签名测试客户端",
                60,
                null,
                "127.0.0.1",
                "signature-create-" + marker));
        return new Credential(userId, created.client().clientId(), created.clientSecret());
    }

    private void assertAuthenticationFailed(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("OPENAPI_AUTHENTICATION_FAILED"));
    }

    private int nonceCount(String clientId, String nonce) {
        return jdbcTemplate.queryForObject("""
                select count(*) from biz_idempotency_record
                where scope = 'OPENAPI_SIGNATURE_NONCE' and owner_id = ? and idempotency_key = ?
                """, Integer.class, clientId, nonce);
    }

    private void insertNonce(
            String clientId,
            String nonce,
            String requestHash,
            LocalDateTime expiresAt) {
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update("""
                insert into biz_idempotency_record (
                    scope, owner_id, idempotency_key, request_hash,
                    biz_type, status, response_code, expires_at, created_at, updated_at)
                values ('OPENAPI_SIGNATURE_NONCE', ?, ?, ?,
                        'OPENAPI_REQUEST', 'SUCCESS', 'OPENAPI_AUTHENTICATED', ?, ?, ?)
                """, clientId, nonce, requestHash, expiresAt, now, now);
    }

    private static MockHttpServletRequestBuilder request(
            String target,
            byte[] body,
            SignedHeaders headers) {
        return request(
                "GET", target, body, headers, OpenApiRequestCanonicalizer.ALGORITHM);
    }

    private static MockHttpServletRequestBuilder request(
            String method,
            String target,
            byte[] body,
            SignedHeaders headers,
            String signatureVersion) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .request(HttpMethod.valueOf(method), URI.create(target))
                .content(body)
                .header("X-Api-Client-Id", headers.clientId())
                .header("X-Api-Timestamp", headers.timestamp())
                .header("X-Api-Nonce", headers.nonce())
                .header("X-Api-Signature-Version", signatureVersion)
                .header("X-Api-Signature", headers.signature());
    }

    private static MockHttpServletRequestBuilder requestWithoutHeader(
            String target,
            byte[] body,
            SignedHeaders headers,
            String excludedHeader) {
        MockHttpServletRequestBuilder request = get(URI.create(target)).content(body);
        if (!"X-Api-Client-Id".equals(excludedHeader)) {
            request.header("X-Api-Client-Id", headers.clientId());
        }
        if (!"X-Api-Timestamp".equals(excludedHeader)) {
            request.header("X-Api-Timestamp", headers.timestamp());
        }
        if (!"X-Api-Nonce".equals(excludedHeader)) {
            request.header("X-Api-Nonce", headers.nonce());
        }
        if (!"X-Api-Signature-Version".equals(excludedHeader)) {
            request.header("X-Api-Signature-Version", OpenApiRequestCanonicalizer.ALGORITHM);
        }
        if (!"X-Api-Signature".equals(excludedHeader)) {
            request.header("X-Api-Signature", headers.signature());
        }
        return request;
    }

    private static SignedHeaders sign(
            Credential credential,
            String path,
            String rawQuery,
            byte[] body,
            long timestamp,
            String nonce) throws Exception {
        return sign(credential, "GET", path, rawQuery, body, timestamp, nonce);
    }

    private static SignedHeaders sign(
            Credential credential,
            String method,
            String path,
            String rawQuery,
            byte[] body,
            long timestamp,
            String nonce) throws Exception {
        String timestampValue = Long.toString(timestamp);
        String canonical = OpenApiRequestCanonicalizer.canonicalize(
                method, path, rawQuery, body, timestampValue, nonce, credential.clientId()).value();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                credential.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return new SignedHeaders(
                credential.clientId(),
                timestampValue,
                nonce,
                HEX.formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8))));
    }

    private static long now() {
        return Instant.now().getEpochSecond();
    }

    private static String nonce() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private record Credential(Long userId, String clientId, String secret) {
    }

    private record SignedHeaders(
            String clientId,
            String timestamp,
            String nonce,
            String signature) {

        SignedHeaders withSignature(String replacement) {
            return new SignedHeaders(clientId, timestamp, nonce, replacement);
        }

        SignedHeaders withClientId(String replacement) {
            return new SignedHeaders(replacement, timestamp, nonce, signature);
        }

        SignedHeaders withTimestamp(String replacement) {
            return new SignedHeaders(clientId, replacement, nonce, signature);
        }

        SignedHeaders withNonce(String replacement) {
            return new SignedHeaders(clientId, timestamp, replacement, signature);
        }
    }
}
