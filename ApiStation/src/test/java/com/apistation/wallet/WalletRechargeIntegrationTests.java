package com.apistation.wallet;

import com.apistation.wallet.internal.application.CreateWalletRechargeCommand;
import com.apistation.wallet.internal.application.CreateWalletRechargeResult;
import com.apistation.wallet.internal.application.WalletRechargeService;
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
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
class WalletRechargeIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final WalletRechargeService rechargeService;

    @Autowired
    WalletRechargeIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            WalletRechargeService rechargeService) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.rechargeService = rechargeService;
    }

    @Test
    void createRequiresCsrfAndValidExactAmountAndExistingActiveAccount() throws Exception {
        mockMvc.perform(get("/api/wallet/recharges"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        UserSession user = userSession("recharge_validation_user");
        mockMvc.perform(post("/api/wallet/recharges")
                        .session(user.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rechargeBody("CNY", "1.0000", "csrf-idem")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));

        postRecharge(user, "CNY", "0.0000", "zero-idem")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        postRecharge(user, "CNY", "0.00001", "precision-idem")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        postRecharge(user, "USD", "1.0000", "missing-account-idem")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_NOT_FOUND"));

        assertEquals(0, count("wallet_recharge_order"));
        assertEquals(0, count("wallet_transaction"));
    }

    @Test
    void testRechargeIsExactPaidAndIdempotentWithOrderBalanceAndLedgerInSync() throws Exception {
        UserSession user = userSession("recharge_exact_user");
        long accountId = openedAccountId(user, "CNY");

        MvcResult created = postRecharge(user, "cny", "10.125", "recharge-exact-idem")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.amount").value(10.125))
                .andExpect(jsonPath("$.data.currency").value("CNY"))
                .andExpect(jsonPath("$.data.channel").value("TEST"))
                .andExpect(jsonPath("$.data.status").value("PAID"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andReturn();
        String rechargeNo = JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.rechargeNo");

        postRecharge(user, "CNY", "10.1250", "recharge-exact-idem")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rechargeNo").value(rechargeNo))
                .andExpect(jsonPath("$.data.status").value("PAID"));
        postRecharge(user, "CNY", "10.1251", "recharge-exact-idem")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WALLET_RECHARGE_IDEMPOTENCY_CONFLICT"));

        assertEquals(1, count("wallet_recharge_order"));
        assertEquals(1, count("wallet_transaction"));
        assertEquals(new BigDecimal("10.1250"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
        assertEquals(rechargeNo, jdbcTemplate.queryForObject(
                "select biz_no from wallet_transaction where user_id = ?",
                String.class,
                user.userId()));
        assertEquals("RECHARGE", jdbcTemplate.queryForObject(
                "select biz_type from wallet_transaction where user_id = ?",
                String.class,
                user.userId()));

        mockMvc.perform(get("/api/wallet/recharges/{rechargeNo}", rechargeNo)
                        .session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(accountId));
        mockMvc.perform(get("/api/wallet/recharges")
                        .session(user.session())
                        .param("accountId", Long.toString(accountId))
                        .param("currency", "cny")
                        .param("channel", "test")
                        .param("status", "paid")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].rechargeNo").value(rechargeNo));
    }

    @Test
    void usersAreIsolatedAndOnlyAdminCanQueryAllRechargeOrders() throws Exception {
        UserSession first = userSession("recharge_owner_one");
        UserSession second = userSession("recharge_owner_two");
        AdminSession admin = adminSession("recharge_query_admin");
        openedAccountId(first, "CNY");
        long secondAccountId = openedAccountId(second, "CNY");

        MvcResult created = postRecharge(second, "CNY", "2.0000", "owner-two-idem")
                .andExpect(status().isCreated())
                .andReturn();
        String rechargeNo = JsonPath.read(
                created.getResponse().getContentAsString(), "$.data.rechargeNo");

        mockMvc.perform(get("/api/wallet/recharges/{rechargeNo}", rechargeNo)
                        .session(first.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_RECHARGE_NOT_FOUND"));
        mockMvc.perform(get("/api/wallet/recharges").session(first.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/admin-api/wallet/recharges").session(first.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        mockMvc.perform(get("/admin-api/wallet/recharges/{rechargeNo}", rechargeNo)
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(second.userId()));
        mockMvc.perform(get("/admin-api/wallet/recharges")
                        .session(admin.session())
                        .param("userId", second.userId().toString())
                        .param("accountId", Long.toString(secondAccountId))
                        .param("currency", "CNY")
                        .param("channel", "TEST")
                        .param("status", "PAID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].rechargeNo").value(rechargeNo));
    }

    @Test
    void frozenAccountCannotRechargeAndCreatesNoFinancialRecords() throws Exception {
        AdminSession admin = adminSession("recharge_frozen_admin");
        UserSession user = admin.asUser();
        long accountId = openedAccountId(user, "CNY");
        changeAccountStatus(admin, accountId, "FROZEN", 0)
                .andExpect(status().isOk());

        postRecharge(user, "CNY", "3.0000", "frozen-recharge-idem")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("WALLET_ACCOUNT_UNAVAILABLE"));

        assertEquals(0, count("wallet_recharge_order"));
        assertEquals(0, count("wallet_transaction"));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
    }

    @Test
    void concurrentIdenticalRechargeCreatesOneOrderOneLedgerEntryAndOneBalanceChange() throws Exception {
        UserSession user = userSession("recharge_concurrent_user");
        long accountId = openedAccountId(user, "CNY");
        CreateWalletRechargeCommand command = new CreateWalletRechargeCommand(
                user.userId(), "CNY", new BigDecimal("4.2500"), "concurrent-recharge-idem");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<CreateWalletRechargeResult>> futures = List.of(
                    executor.submit(() -> concurrentRecharge(command, ready, start)),
                    executor.submit(() -> concurrentRecharge(command, ready, start)));
            ready.await();
            start.countDown();
            CreateWalletRechargeResult first = futures.get(0).get();
            CreateWalletRechargeResult second = futures.get(1).get();

            assertEquals(first.recharge().rechargeNo(), second.recharge().rechargeNo());
            assertEquals(1, (first.created() ? 1 : 0) + (second.created() ? 1 : 0));
            assertEquals(1, count("wallet_recharge_order"));
            assertEquals(1, count("wallet_transaction"));
            assertEquals(new BigDecimal("4.2500"), jdbcTemplate.queryForObject(
                    "select available_balance from wallet_account where id = ?",
                    BigDecimal.class,
                    accountId));
            assertEquals(1L, jdbcTemplate.queryForObject(
                    "select version from wallet_account where id = ?", Long.class, accountId));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void ledgerFailureRollsBackRechargeOrderAndAccountBalance() throws Exception {
        UserSession user = userSession("recharge_rollback_user");
        long accountId = openedAccountId(user, "CNY");
        jdbcTemplate.execute("drop table wallet_transaction");

        postRecharge(user, "CNY", "6.0000", "rollback-recharge-idem")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"));

        assertEquals(0, count("wallet_recharge_order"));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId));
        assertEquals(0L, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private CreateWalletRechargeResult concurrentRecharge(
            CreateWalletRechargeCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return rechargeService.createTest(command);
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
        MockHttpSession session = loginSession(username);
        return new UserSession(userId, session, csrfToken(session));
    }

    private AdminSession adminSession(String username) throws Exception {
        long userId = register(username);
        grantAdminRole(username);
        MockHttpSession session = loginSession(username);
        return new AdminSession(userId, session, csrfToken(session));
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

    private long openedAccountId(UserSession user, String currency) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/wallet/accounts")
                        .session(user.session())
                        .header("X-CSRF-TOKEN", user.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"%s"}
                                """.formatted(currency)))
                .andExpect(status().isCreated())
                .andReturn();
        Number accountId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return accountId.longValue();
    }

    private ResultActions postRecharge(
            UserSession user,
            String currency,
            String amount,
            String idempotencyKey) throws Exception {
        return mockMvc.perform(post("/api/wallet/recharges")
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(rechargeBody(currency, amount, idempotencyKey)));
    }

    private ResultActions changeAccountStatus(
            AdminSession admin,
            long accountId,
            String status,
            long version) throws Exception {
        return mockMvc.perform(patch("/admin-api/wallet/accounts/{accountId}/status", accountId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","version":%d,"reason":"充值冻结测试"}
                        """.formatted(status, version)));
    }

    private void grantAdminRole(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp from sys_user u
                join sys_role r on r.role_code = 'ADMIN' where u.username = ?
                """, username));
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    private static String rechargeBody(
            String currency,
            String amount,
            String idempotencyKey) {
        return """
                {"currency":"%s","amount":%s,"idempotencyKey":"%s"}
                """.formatted(currency, amount, idempotencyKey);
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record AdminSession(Long userId, MockHttpSession session, String csrfToken) {
        UserSession asUser() {
            return new UserSession(userId, session, csrfToken);
        }
    }
}
