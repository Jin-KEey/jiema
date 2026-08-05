package com.apistation.openapi;

import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientManagementService;
import com.apistation.openapi.internal.application.ApiClientSecretIssueResult;
import com.apistation.openapi.internal.application.CreateApiClientCommand;
import com.apistation.openapi.internal.application.ResetApiClientSecretCommand;
import com.apistation.openapi.internal.application.UpdateApiClientIpWhitelistCommand;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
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
class ApiClientManagementIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final PasswordEncoder passwordEncoder;
    private final ApiClientManagementService managementService;

    @Autowired
    ApiClientManagementIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            PasswordEncoder passwordEncoder,
            ApiClientManagementService managementService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.passwordEncoder = passwordEncoder;
        this.managementService = managementService;
    }

    @Test
    void createShowsSecretOncePersistsHashAndCiphertextAndUsesNoStore() throws Exception {
        UserSession user = userSession("api_client_create_user");

        mockMvc.perform(post("/api/api-clients")
                        .session(user.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createJson("未带 CSRF", 60, null)))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", "no-store"));

        MvcResult createdResult = create(user, "主调用客户端", 120, LocalDateTime.now().plusDays(30))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.data.client.clientName").value("主调用客户端"))
                .andExpect(jsonPath("$.data.client.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.client.rateLimitPerMinute").value(120))
                .andExpect(jsonPath("$.data.client.ipWhitelist").isEmpty())
                .andExpect(jsonPath("$.data.client.version").value(0))
                .andExpect(jsonPath("$.data.clientSecret").isString())
                .andExpect(content().string(not(containsString("secretHash"))))
                .andExpect(content().string(not(containsString("secretCiphertext"))))
                .andReturn();
        CreatedCredential created = credential(createdResult);

        assertTrue(created.clientId().matches("client_[A-Za-z0-9_-]{32}"));
        assertTrue(created.secret().matches("secret_[A-Za-z0-9_-]{43}"));
        String storedHash = jdbcTemplate.queryForObject(
                "select secret_hash from api_client where client_id = ?",
                String.class,
                created.clientId());
        String storedCiphertext = jdbcTemplate.queryForObject(
                "select secret_ciphertext from api_client where client_id = ?",
                String.class,
                created.clientId());
        assertTrue(passwordEncoder.matches(created.secret(), storedHash));
        assertTrue(storedCiphertext.startsWith("v1:"));
        assertFalse(storedCiphertext.contains(created.secret()));
        assertEquals("test-v1", jdbcTemplate.queryForObject(
                "select secret_key_version from api_client where client_id = ?",
                String.class,
                created.clientId()));

        mockMvc.perform(get("/api/api-clients/{clientId}", created.clientId())
                        .session(user.session()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.clientId").value(created.clientId()))
                .andExpect(content().string(not(containsString(created.secret()))))
                .andExpect(content().string(not(containsString("clientSecret"))))
                .andExpect(content().string(not(containsString("secretHash"))))
                .andExpect(content().string(not(containsString("secretCiphertext"))));
        mockMvc.perform(get("/api/api-clients").session(user.session()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(content().string(not(containsString(created.secret()))));

        String audit = jdbcTemplate.queryForObject(
                "select detail_json from sys_operation_log where operation = 'API_CLIENT_CREATE'",
                String.class);
        assertTrue(audit.contains(created.clientId()));
        assertFalse(audit.contains(created.secret()));
        assertFalse(audit.toLowerCase().contains("hash"));
        assertFalse(audit.toLowerCase().contains("cipher"));
    }

    @Test
    void ownershipIsEnforcedForReadResetAndDisable() throws Exception {
        UserSession owner = userSession("api_client_owner");
        CreatedCredential created = credential(create(owner, "所有者客户端", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        UserSession other = userSession("api_client_other");

        mockMvc.perform(get("/api/api-clients/{clientId}", created.clientId())
                        .session(other.session()))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_NOT_FOUND"))
                .andExpect(content().string(not(containsString(created.secret()))));
        reset(other, created.clientId(), 0, null, "越权重置")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_NOT_FOUND"));
        disable(other, created.clientId(), 0, "越权禁用")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_NOT_FOUND"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select version from api_client where client_id = ?",
                Integer.class,
                created.clientId()));
        assertEquals(2, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operator_id = ? and result = 'FAILED'
                  and operation in ('API_CLIENT_SECRET_RESET', 'API_CLIENT_DISABLE')
                """, Integer.class, other.userId()));
    }

    @Test
    void resetRotatesSecretAtomicallyRedactsReasonAndInvalidatesOldSecret() throws Exception {
        UserSession user = userSession("api_client_reset_user");
        CreatedCredential created = credential(create(user, "轮换客户端", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        String previousHash = storedHash(created.clientId());
        String previousCiphertext = storedCiphertext(created.clientId());

        MvcResult resetResult = reset(
                user,
                created.clientId(),
                0,
                LocalDateTime.now().plusDays(90),
                "例行轮换 secret=must_not_persist")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.client.version").value(1))
                .andExpect(jsonPath("$.data.client.status").value("ACTIVE"))
                .andReturn();
        CreatedCredential rotated = credential(resetResult);

        assertNotEquals(created.secret(), rotated.secret());
        assertFalse(passwordEncoder.matches(created.secret(), storedHash(created.clientId())));
        assertTrue(passwordEncoder.matches(rotated.secret(), storedHash(created.clientId())));
        assertNotEquals(previousHash, storedHash(created.clientId()));
        assertNotEquals(previousCiphertext, storedCiphertext(created.clientId()));
        String audit = jdbcTemplate.queryForObject("""
                select detail_json from sys_operation_log
                where operation = 'API_CLIENT_SECRET_RESET' and result = 'SUCCESS'
                """, String.class);
        assertTrue(audit.contains("secret=[REDACTED]"));
        assertFalse(audit.contains("must_not_persist"));
        assertFalse(audit.contains(rotated.secret()));
    }

    @Test
    void disableUsesVersionAndResetCanReactivateOnlyWithANewSecret() throws Exception {
        UserSession user = userSession("api_client_disable_user");
        CreatedCredential created = credential(create(user, "停用客户端", 60, null)
                .andExpect(status().isCreated())
                .andReturn());

        disable(user, created.clientId(), 0, "停止使用")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.version").value(1));
        disable(user, created.clientId(), 0, "旧版本重复停用")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_STATE_CONFLICT"));
        disable(user, created.clientId(), 1, "同状态重复停用")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPENAPI_INVALID_API_CLIENT_TRANSITION"));

        MvcResult resetResult = reset(user, created.clientId(), 1, null, "重新启用并换密钥")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.client.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.client.version").value(2))
                .andReturn();
        CreatedCredential reactivated = credential(resetResult);
        assertNotEquals(created.secret(), reactivated.secret());
        assertFalse(passwordEncoder.matches(created.secret(), storedHash(created.clientId())));
        assertTrue(passwordEncoder.matches(reactivated.secret(), storedHash(created.clientId())));
    }

    @Test
    void elapsedExpirationIsVisibleAndRequiresFutureExpirationForReset() throws Exception {
        UserSession user = userSession("api_client_expired_user");
        CreatedCredential created = credential(create(
                user, "到期客户端", 60, LocalDateTime.now().plusDays(1))
                .andExpect(status().isCreated())
                .andReturn());
        jdbcTemplate.update(
                "update api_client set expires_at = ? where client_id = ?",
                LocalDateTime.now().minusMinutes(1),
                created.clientId());

        mockMvc.perform(get("/api/api-clients/{clientId}", created.clientId())
                        .session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXPIRED"));
        mockMvc.perform(get("/api/api-clients")
                        .session(user.session())
                        .param("status", "expired"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].status").value("EXPIRED"));
        reset(user, created.clientId(), 0, null, "未延长有效期")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OPENAPI_INVALID_API_CLIENT_REQUEST"));
        reset(user, created.clientId(), 0, LocalDateTime.now().plusDays(7), "续期并轮换")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.client.status").value("ACTIVE"));
    }

    @Test
    void validationAndFutureOpenApiRemainFailClosed() throws Exception {
        mockMvc.perform(get("/api/api-clients"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"));
        UserSession user = userSession("api_client_validation_user");

        create(user, "", 0, LocalDateTime.now().minusDays(1))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/api/api-clients")
                        .session(user.session())
                        .param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("OPENAPI_INVALID_API_CLIENT_QUERY"));
        mockMvc.perform(get("/open-api/v1/orders").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from api_client", Integer.class));
    }

    @Test
    void highRiskWritesRequireCorrectCurrentPasswordWithoutSideEffectsOrDisclosure()
            throws Exception {
        UserSession user = userSession("api_client_reauthentication_user");
        String wrongPassword = "SyntheticWrongPass456!";

        mockMvc.perform(post("/api/api-clients")
                        .session(user.session())
                        .header("X-CSRF-TOKEN", user.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "clientName": "missing password",
                                  "rateLimitPerMinute": 60,
                                  "expiresAt": null
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        create(user, "wrong password", 60, null, wrongPassword)
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INCORRECT"))
                .andExpect(content().string(not(containsString(wrongPassword))));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from api_client", Integer.class));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from sys_operation_log", Integer.class));

        CreatedCredential created = credential(create(user, "reauthenticated client", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        reset(user, created.clientId(), 0, null, "wrong reset", wrongPassword)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INCORRECT"));
        disable(user, created.clientId(), 0, "wrong disable", wrongPassword)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INCORRECT"));
        updateWhitelist(
                user,
                created.clientId(),
                0,
                List.of("203.0.113.0/24"),
                "wrong whitelist",
                wrongPassword)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INCORRECT"));

        assertEquals(0, jdbcTemplate.queryForObject(
                "select version from api_client where client_id = ?",
                Integer.class,
                created.clientId()));
        List<String> audits = jdbcTemplate.queryForList(
                "select detail_json from sys_operation_log", String.class);
        assertEquals(1, audits.size());
        assertTrue(audits.stream().noneMatch(value -> value.contains(PASSWORD)));
        assertTrue(audits.stream().noneMatch(value -> value.contains(wrongPassword)));
    }

    @Test
    void concurrentResetHasOneWinnerAndNeverRestoresAnOldSecret() throws Exception {
        UserSession user = userSession("api_client_concurrent_user");
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                user.userId(), "并发轮换客户端", 60, null,
                "127.0.0.1", "concurrent-create"));
        int workers = 8;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<String> winners = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
            List<Future<String>> futures = new ArrayList<>();
            for (int index = 0; index < workers; index++) {
                int sequence = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return managementService.resetSecret(new ResetApiClientSecretCommand(
                                user.userId(),
                                created.client().clientId(),
                                0,
                                null,
                                "并发轮换 " + sequence,
                                "127.0.0.1",
                                "concurrent-reset-" + sequence)).clientSecret();
                    } catch (BusinessException exception) {
                        assertEquals(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT, exception.errorCode());
                        return null;
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<String> future : futures) {
                String value = future.get();
                if (value != null) {
                    winners.add(value);
                }
            }
        }

        assertEquals(1, winners.size());
        assertFalse(passwordEncoder.matches(
                created.clientSecret(), storedHash(created.client().clientId())));
        assertTrue(passwordEncoder.matches(
                winners.getFirst(), storedHash(created.client().clientId())));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select version from api_client where client_id = ?",
                Integer.class,
                created.client().clientId()));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'API_CLIENT_SECRET_RESET' and result = 'SUCCESS'
                """, Integer.class));
    }

    @Test
    void ipWhitelistUpdateRequiresCsrfAndOwnershipAndPersistsOnlyCanonicalJson() throws Exception {
        UserSession owner = userSession("api_client_whitelist_owner");
        CreatedCredential created = credential(create(owner, "whitelist client", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        UserSession other = userSession("api_client_whitelist_other");

        mockMvc.perform(put("/api/api-clients/{clientId}/ip-whitelist", created.clientId())
                        .session(owner.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(whitelistJson(0, List.of("203.0.113.0/24"), "missing csrf")))
                .andExpect(status().isForbidden());
        updateWhitelist(other, created.clientId(), 0, List.of("203.0.113.1"), "not owner")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("OPENAPI_API_CLIENT_NOT_FOUND"));

        updateWhitelist(
                owner,
                created.clientId(),
                0,
                List.of("2001:DB8::1", "203.0.113.0/24", "2001:db8:0:0:0:0:0:1"),
                "restrict source networks")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.ipWhitelist[0]").value("203.0.113.0/24"))
                .andExpect(jsonPath("$.data.ipWhitelist[1]")
                        .value("2001:db8:0:0:0:0:0:1"))
                .andExpect(jsonPath("$.data.ipWhitelist.length()").value(2));

        assertEquals("[\"203.0.113.0/24\",\"2001:db8:0:0:0:0:0:1\"]",
                jdbcTemplate.queryForObject(
                        "select ip_whitelist_json from api_client where client_id = ?",
                        String.class,
                        created.clientId()));
        String audit = jdbcTemplate.queryForObject("""
                select detail_json from sys_operation_log
                where operation = 'API_CLIENT_IP_WHITELIST_UPDATE' and result = 'SUCCESS'
                """, String.class);
        assertTrue(audit.contains("previousEntryCount"));
        assertTrue(audit.contains("currentEntryCount"));
        assertFalse(audit.contains("203.0.113"));
        assertFalse(audit.contains("2001:db8"));

        mockMvc.perform(get("/api/api-clients/{clientId}", created.clientId())
                        .session(owner.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ipWhitelist.length()").value(2));
    }

    @Test
    void concurrentIpWhitelistUpdateHasExactlyOneWinner() throws Exception {
        UserSession user = userSession("api_client_whitelist_concurrent");
        ApiClientSecretIssueResult created = managementService.create(new CreateApiClientCommand(
                user.userId(), "concurrent whitelist", 60, null,
                "127.0.0.1", "whitelist-concurrent-create"));
        int workers = 8;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        List<List<String>> winners = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(workers)) {
            List<Future<List<String>>> futures = new ArrayList<>();
            for (int index = 0; index < workers; index++) {
                int sequence = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        return managementService.updateIpWhitelist(
                                new UpdateApiClientIpWhitelistCommand(
                                        user.userId(),
                                        created.client().clientId(),
                                        0,
                                        List.of("203.0.113." + (sequence + 1)),
                                        "concurrent update " + sequence,
                                        "127.0.0.1",
                                        "whitelist-concurrent-" + sequence)).ipWhitelist();
                    } catch (BusinessException exception) {
                        assertEquals(
                                OpenApiErrorCode.API_CLIENT_STATE_CONFLICT,
                                exception.errorCode());
                        return null;
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<List<String>> future : futures) {
                List<String> value = future.get();
                if (value != null) {
                    winners.add(value);
                }
            }
        }

        assertEquals(1, winners.size());
        assertEquals(1, jdbcTemplate.queryForObject(
                "select version from api_client where client_id = ?",
                Integer.class,
                created.client().clientId()));
        assertEquals(1, jdbcTemplate.queryForObject("""
                select count(*) from sys_operation_log
                where operation = 'API_CLIENT_IP_WHITELIST_UPDATE' and result = 'SUCCESS'
                """, Integer.class));
    }

    @Test
    void disabledClientWhitelistCanBeMaintainedWithoutReactivation() throws Exception {
        UserSession user = userSession("api_client_wl_disabled");
        CreatedCredential created = credential(create(user, "disabled whitelist", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        disable(user, created.clientId(), 0, "disable before maintenance")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));

        updateWhitelist(
                user,
                created.clientId(),
                1,
                List.of("203.0.113.1"),
                "prepare whitelist while disabled")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.status").value("DISABLED"));
        updateWhitelist(user, created.clientId(), 2, List.of(), "clear whitelist")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(3))
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andExpect(jsonPath("$.data.ipWhitelist").isEmpty());
    }

    @Test
    void ipWhitelistWriteRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        UserSession user = userSession("api_client_wl_audit_rollback");
        CreatedCredential created = credential(create(user, "audit rollback whitelist", 60, null)
                .andExpect(status().isCreated())
                .andReturn());
        jdbcTemplate.execute("drop table sys_operation_log");

        updateWhitelist(user, created.clientId(), 0, List.of("203.0.113.0/24"), "rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select version from api_client where client_id = ?",
                Integer.class,
                created.clientId()));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from api_client where client_id = ? and ip_whitelist_json is not null",
                Integer.class,
                created.clientId()));
    }

    @Test
    void clientWriteRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        UserSession user = userSession("api_client_audit_rollback_user");
        jdbcTemplate.execute("drop table sys_operation_log");

        create(user, "审计回滚客户端", 60, null)
                .andExpect(status().isInternalServerError())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));
        assertEquals(0, jdbcTemplate.queryForObject(
                "select count(*) from api_client", Integer.class));
    }

    private UserSession userSession(String username) throws Exception {
        MvcResult registerResult = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(
                registerResult.getResponse().getContentAsString(), "$.data.id");
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "username": "%s",
                                  "password": "%s"
                                }
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertNotNull(session);
        MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn();
        String csrf = JsonPath.read(
                csrfResult.getResponse().getContentAsString(), "$.data.token");
        return new UserSession(userId.longValue(), session, csrf);
    }

    private ResultActions create(
            UserSession user,
            String clientName,
            Integer rateLimit,
            LocalDateTime expiresAt) throws Exception {
        return create(user, clientName, rateLimit, expiresAt, PASSWORD);
    }

    private ResultActions create(
            UserSession user,
            String clientName,
            Integer rateLimit,
            LocalDateTime expiresAt,
            String currentPassword) throws Exception {
        return mockMvc.perform(post("/api/api-clients")
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", "api-client-create-test")
                .contentType(MediaType.APPLICATION_JSON)
                .content(createJson(clientName, rateLimit, expiresAt, currentPassword)));
    }

    private ResultActions reset(
            UserSession user,
            String clientId,
            long version,
            LocalDateTime expiresAt,
            String reason) throws Exception {
        return reset(user, clientId, version, expiresAt, reason, PASSWORD);
    }

    private ResultActions reset(
            UserSession user,
            String clientId,
            long version,
            LocalDateTime expiresAt,
            String reason,
            String currentPassword) throws Exception {
        String expirationField = expiresAt == null
                ? "\"expiresAt\": null,"
                : "\"expiresAt\": \"" + expiresAt + "\",";
        return mockMvc.perform(post("/api/api-clients/{clientId}/secret/reset", clientId)
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", "api-client-reset-test")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "version": %d,
                          %s
                          "reason": "%s",
                          "currentPassword": "%s"
                        }
                        """.formatted(version, expirationField, reason, currentPassword)));
    }

    private ResultActions disable(
            UserSession user,
            String clientId,
            long version,
            String reason) throws Exception {
        return disable(user, clientId, version, reason, PASSWORD);
    }

    private ResultActions disable(
            UserSession user,
            String clientId,
            long version,
            String reason,
            String currentPassword) throws Exception {
        return mockMvc.perform(post("/api/api-clients/{clientId}/disable", clientId)
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", "api-client-disable-test")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "version": %d,
                          "reason": "%s",
                          "currentPassword": "%s"
                        }
                        """.formatted(version, reason, currentPassword)));
    }

    private ResultActions updateWhitelist(
            UserSession user,
            String clientId,
            long version,
            List<String> entries,
            String reason) throws Exception {
        return updateWhitelist(user, clientId, version, entries, reason, PASSWORD);
    }

    private ResultActions updateWhitelist(
            UserSession user,
            String clientId,
            long version,
            List<String> entries,
            String reason,
            String currentPassword) throws Exception {
        return mockMvc.perform(put("/api/api-clients/{clientId}/ip-whitelist", clientId)
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", "api-client-whitelist-test")
                .contentType(MediaType.APPLICATION_JSON)
                .content(whitelistJson(version, entries, reason, currentPassword)));
    }

    private static String whitelistJson(long version, List<String> entries, String reason) {
        return whitelistJson(version, entries, reason, PASSWORD);
    }

    private static String whitelistJson(
            long version,
            List<String> entries,
            String reason,
            String currentPassword) {
        String jsonEntries = entries.stream()
                .map(entry -> "\"" + entry + "\"")
                .reduce((left, right) -> left + "," + right)
                .orElse("");
        return """
                {
                  "version": %d,
                  "ipWhitelist": [%s],
                  "reason": "%s",
                  "currentPassword": "%s"
                }
                """.formatted(version, jsonEntries, reason, currentPassword);
    }

    private static String createJson(
            String clientName,
            Integer rateLimit,
            LocalDateTime expiresAt) {
        return createJson(clientName, rateLimit, expiresAt, PASSWORD);
    }

    private static String createJson(
            String clientName,
            Integer rateLimit,
            LocalDateTime expiresAt,
            String currentPassword) {
        String rateLimitField = rateLimit == null ? "null" : rateLimit.toString();
        String expiresAtField = expiresAt == null ? "null" : "\"" + expiresAt + "\"";
        return """
                {
                  "clientName": "%s",
                  "rateLimitPerMinute": %s,
                  "expiresAt": %s,
                  "currentPassword": "%s"
                }
                """.formatted(clientName, rateLimitField, expiresAtField, currentPassword);
    }

    private static CreatedCredential credential(MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString();
        String clientId = JsonPath.read(body, "$.data.client.clientId");
        String secret = JsonPath.read(body, "$.data.clientSecret");
        Number version = JsonPath.read(body, "$.data.client.version");
        return new CreatedCredential(clientId, secret, version.longValue());
    }

    private String storedHash(String clientId) {
        return jdbcTemplate.queryForObject(
                "select secret_hash from api_client where client_id = ?",
                String.class,
                clientId);
    }

    private String storedCiphertext(String clientId) {
        return jdbcTemplate.queryForObject(
                "select secret_ciphertext from api_client where client_id = ?",
                String.class,
                clientId);
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record CreatedCredential(String clientId, String secret, long version) {
    }
}
