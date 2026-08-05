package com.apistation.wallet;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/wallet-account-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/wallet-account-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/wallet-account-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class WalletAccountIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    WalletAccountIntegrationTests(MockMvc mockMvc, JdbcTemplate jdbcTemplate) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void walletEndpointsRequireLoginAndAdminEndpointsRequireAdminRole() throws Exception {
        mockMvc.perform(get("/api/wallet/accounts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        UserSession user = userSession("wallet_normal_user");
        mockMvc.perform(get("/api/wallet/accounts").session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get("/admin-api/wallet/accounts").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(patch("/admin-api/wallet/accounts/1/status")
                        .session(user.session())
                        .header("X-CSRF-TOKEN", user.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status":"FROZEN","version":0,"reason":"越权"}
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    void userOpensNormalizedAccountIdempotentlyWithExactZeroBalancesAndAudit() throws Exception {
        AdminSession admin = adminSession("wallet_open_admin");

        MvcResult created = openAccount(admin.session(), admin.csrfToken(), "cny", "wallet-open-001")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.availableBalance").value(0))
                .andExpect(jsonPath("$.data.frozenBalance").value(0))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.version").value(0))
                .andReturn();
        Number accountId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");

        openAccount(admin.session(), admin.csrfToken(), "CNY", "wallet-open-repeat")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(accountId.longValue()));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from wallet_account where user_id = ? and currency = 'CNY'",
                Integer.class, admin.userId()));
        assertEquals("0.0000", jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class, accountId.longValue()).toPlainString());
        assertEquals("0.0000", jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class, accountId.longValue()).toPlainString());

        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "WALLET_ACCOUNT_CREATE")
                        .param("targetId", accountId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].module").value("WALLET"))
                .andExpect(jsonPath("$.data.items[0].operatorType").value("USER"))
                .andExpect(jsonPath("$.data.items[0].detail.currency").value("CNY"))
                .andExpect(jsonPath("$.data.items[0].traceId").value("wallet-open-001"));
    }

    @Test
    void openingRequiresCsrfAndCurrencyValidationAndMissingCurrencyIsStable() throws Exception {
        UserSession user = userSession("wallet_validation_user");

        mockMvc.perform(post("/api/wallet/accounts")
                        .session(user.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"CNY"}
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        openAccount(user.session(), user.csrfToken(), "CN", "wallet-invalid-currency")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        mockMvc.perform(get("/api/wallet/accounts/USD").session(user.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_NOT_FOUND"));

        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from wallet_account", Integer.class));
    }

    @Test
    void usersCanOnlyReadTheirOwnAccounts() throws Exception {
        UserSession first = userSession("wallet_owner_one");
        UserSession second = userSession("wallet_owner_two");
        openAccount(first.session(), first.csrfToken(), "CNY", "wallet-owner-open")
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/wallet/accounts").session(first.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get("/api/wallet/accounts").session(second.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get("/api/wallet/accounts/CNY").session(second.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_NOT_FOUND"));
    }

    @Test
    void adminCanQueryDetailAndStableFilteredPage() throws Exception {
        AdminSession admin = adminSession("wallet_query_admin");
        UserSession user = userSession("wallet_query_user");
        long adminAccountId = openedAccountId(admin.session(), admin.csrfToken(), "CNY", "wallet-query-admin");
        long userAccountId = openedAccountId(user.session(), user.csrfToken(), "USD", "wallet-query-user");

        mockMvc.perform(get("/admin-api/wallet/accounts/{accountId}", userAccountId)
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(user.userId()))
                .andExpect(jsonPath("$.data.currency").value("USD"));
        mockMvc.perform(get("/admin-api/wallet/accounts")
                        .session(admin.session())
                        .param("userId", user.userId().toString())
                        .param("currency", "usd")
                        .param("status", "active")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(userAccountId));
        mockMvc.perform(get("/admin-api/wallet/accounts")
                        .session(admin.session())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(1));
        mockMvc.perform(get("/admin-api/wallet/accounts")
                        .session(admin.session())
                        .param("status", "unknown"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WALLET_INVALID_ACCOUNT_QUERY"));
        assertEquals(2, jdbcTemplate.queryForObject("select count(*) from wallet_account", Integer.class));
        assertNotNull(adminAccountId);
    }

    @Test
    void adminFreezesAndRestoresWithVersionWithoutChangingBalances() throws Exception {
        AdminSession admin = adminSession("wallet_status_admin");
        long accountId = openedAccountId(admin.session(), admin.csrfToken(), "CNY", "wallet-status-open");

        changeStatus(admin, accountId, "FROZEN", 0, "风控冻结 password=hidden", "wallet-status-freeze")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FROZEN"))
                .andExpect(jsonPath("$.data.version").value(1));
        mockMvc.perform(get("/admin-api/audit/operations")
                        .session(admin.session())
                        .param("operation", "WALLET_ACCOUNT_STATUS_CHANGE")
                        .param("targetId", Long.toString(accountId))
                        .param("result", "SUCCESS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].detail.previousStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.items[0].detail.currentStatus").value("FROZEN"))
                .andExpect(jsonPath("$.data.items[0].detail.reason")
                        .value("风控冻结 password=[REDACTED]"))
                .andExpect(content().string(not(containsString("hidden"))));
        changeStatus(admin, accountId, "ACTIVE", 0, "旧版本恢复", "wallet-status-stale")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_STATE_CONFLICT"));
        changeStatus(admin, accountId, "FROZEN", 1, "重复冻结", "wallet-status-repeat")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WALLET_INVALID_ACCOUNT_STATUS_TRANSITION"));
        changeStatus(admin, accountId, "ACTIVE", 1, "解除冻结", "wallet-status-active")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        assertEquals("0.0000", jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class, accountId).toPlainString());
        assertEquals("0.0000", jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class, accountId).toPlainString());
    }

    @Test
    void openingRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        UserSession user = userSession("wallet_open_rollback_user");
        jdbcTemplate.execute("drop table sys_operation_log");

        openAccount(user.session(), user.csrfToken(), "CNY", "wallet-open-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from wallet_account", Integer.class));
    }

    @Test
    void statusChangeRollsBackWhenSuccessAuditCannotBeWritten() throws Exception {
        AdminSession admin = adminSession("wallet_status_rollback_admin");
        long accountId = openedAccountId(
                admin.session(), admin.csrfToken(), "CNY", "wallet-status-rollback-open");
        jdbcTemplate.execute("drop table sys_operation_log");

        changeStatus(admin, accountId, "FROZEN", 0, "审计不可用", "wallet-status-rollback")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals("ACTIVE", jdbcTemplate.queryForObject(
                "select status from wallet_account where id = ?", String.class, accountId));
        assertEquals(0L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private AdminSession adminSession(String username) throws Exception {
        UserSession user = userSession(username, true);
        return new AdminSession(user.userId(), user.session(), user.csrfToken());
    }

    private UserSession userSession(String username) throws Exception {
        return userSession(username, false);
    }

    private UserSession userSession(String username, boolean admin) throws Exception {
        long userId = register(username);
        if (admin) {
            grantAdminRole(username);
        }
        MockHttpSession session = loginSession(username);
        return new UserSession(userId, session, csrfToken(session));
    }

    private long register(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn();
        Number userId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return userId.longValue();
    }

    private MockHttpSession loginSession(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"%s","password":"%s"}
                                """.formatted(username, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        return session;
    }

    private String csrfToken(MockHttpSession session) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf").session(session))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
    }

    private void grantAdminRole(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp from sys_user u
                join sys_role r on r.role_code = 'ADMIN' where u.username = ?
                """, username));
    }

    private ResultActions openAccount(
            MockHttpSession session,
            String csrfToken,
            String currency,
            String requestId) throws Exception {
        return mockMvc.perform(post("/api/wallet/accounts")
                .session(session)
                .header("X-CSRF-TOKEN", csrfToken)
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"%s"}
                        """.formatted(currency)));
    }

    private long openedAccountId(
            MockHttpSession session,
            String csrfToken,
            String currency,
            String requestId) throws Exception {
        MvcResult result = openAccount(session, csrfToken, currency, requestId)
                .andExpect(status().isCreated())
                .andReturn();
        Number accountId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return accountId.longValue();
    }

    private ResultActions changeStatus(
            AdminSession admin,
            long accountId,
            String targetStatus,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(patch("/admin-api/wallet/accounts/{accountId}/status", accountId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","version":%d,"reason":"%s"}
                        """.formatted(targetStatus, version, reason)));
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record AdminSession(Long userId, MockHttpSession session, String csrfToken) {
    }
}
