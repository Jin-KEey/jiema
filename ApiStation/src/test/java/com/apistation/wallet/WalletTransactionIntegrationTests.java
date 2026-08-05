package com.apistation.wallet;

import com.apistation.common.api.error.BusinessException;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
class WalletTransactionIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final WalletLedger walletLedger;

    @Autowired
    WalletTransactionIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            WalletLedger walletLedger) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.walletLedger = walletLedger;
    }

    @Test
    void transactionEndpointsRequireLoginAndAdminRole() throws Exception {
        mockMvc.perform(get("/api/wallet/transactions"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));

        UserSession user = userSession("ledger_auth_user");
        mockMvc.perform(get("/api/wallet/transactions").session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get("/admin-api/wallet/transactions").session(user.session()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    }

    @Test
    void rechargeIsExactIdempotentAndVisibleThroughMineQueries() throws Exception {
        UserSession user = userSession("ledger_recharge_user");
        long accountId = openedAccountId(user, "CNY", "ledger-recharge-open");
        WalletPostingCommand command = posting(
                user.userId(), WalletTransactionType.RECHARGE, "10.1250",
                "recharge-biz", "ledger-recharge-idem", null);

        WalletPostingResult created = walletLedger.post(command);
        WalletPostingResult replayed = walletLedger.post(command);

        assertFalse(created.replayed());
        assertTrue(replayed.replayed());
        assertEquals(created.transactionNo(), replayed.transactionNo());
        assertEquals(new BigDecimal("0.0000"), created.availableBefore());
        assertEquals(new BigDecimal("10.1250"), created.availableAfter());
        assertEquals(WalletTransactionDirection.IN, created.direction());
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where user_id = ?", Integer.class, user.userId()));
        assertAccount(accountId, "10.1250", "0.0000", 1L);

        mockMvc.perform(get("/api/wallet/transactions")
                        .session(user.session())
                        .param("accountId", Long.toString(accountId))
                        .param("currency", "cny")
                        .param("type", "recharge")
                        .param("direction", "in")
                        .param("bizNo", "recharge-biz")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].transactionNo").value(created.transactionNo()))
                .andExpect(jsonPath("$.data.items[0].type").value("RECHARGE"))
                .andExpect(jsonPath("$.data.items[0].availableAfter").value(10.125));
        mockMvc.perform(get("/api/wallet/transactions/{transactionNo}", created.transactionNo())
                        .session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.idempotencyKey").value("ledger-recharge-idem"));
    }

    @Test
    void freezeDebitUnfreezeAndRefundPreserveReferenceAndBalanceHistory() throws Exception {
        UserSession user = userSession("ledger_lifecycle_user");
        long accountId = openedAccountId(user, "CNY", "ledger-lifecycle-open");
        WalletPostingResult recharge = postLedger(user, WalletTransactionType.RECHARGE,
                "20.1234", "life-recharge", "life-idem-1", null);
        WalletPostingResult freeze = postLedger(user, WalletTransactionType.FREEZE,
                "10.1000", "life-freeze", "life-idem-2", null);
        WalletPostingResult debit = postLedger(user, WalletTransactionType.DEBIT,
                "6.0000", "life-debit", "life-idem-3", freeze.transactionNo());
        WalletPostingResult unfreeze = postLedger(user, WalletTransactionType.UNFREEZE,
                "4.1000", "life-unfreeze", "life-idem-4", freeze.transactionNo());
        WalletPostingResult refund = postLedger(user, WalletTransactionType.REFUND,
                "2.0000", "life-refund", "life-idem-5", debit.transactionNo());

        assertEquals(WalletTransactionDirection.FREEZE, freeze.direction());
        assertEquals(WalletTransactionDirection.OUT, debit.direction());
        assertEquals(WalletTransactionDirection.UNFREEZE, unfreeze.direction());
        assertEquals(WalletTransactionDirection.IN, refund.direction());
        assertEquals(new BigDecimal("16.1234"), refund.availableAfter());
        assertEquals(new BigDecimal("0.0000"), refund.frozenAfter());
        assertAccount(accountId, "16.1234", "0.0000", 5L);
        assertEquals(5, jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where account_id = ?", Integer.class, accountId));
        assertEquals(freeze.transactionNo(), jdbcTemplate.queryForObject(
                "select reference_transaction_no from wallet_transaction where transaction_no = ?",
                String.class, debit.transactionNo()));
        assertEquals(debit.transactionNo(), jdbcTemplate.queryForObject(
                "select reference_transaction_no from wallet_transaction where transaction_no = ?",
                String.class, refund.transactionNo()));
        assertNotNull(recharge.transactionNo());
    }

    @Test
    void invalidAmountsBalancesReferencesAndIdempotencyAreStableWithoutExtraWrites() throws Exception {
        UserSession user = userSession("ledger_rejection_user");
        openedAccountId(user, "CNY", "ledger-rejection-open");

        assertError(WalletErrorCode.INVALID_TRANSACTION_REQUEST, () -> walletLedger.post(new WalletPostingCommand(
                user.userId(), "CNY", WalletTransactionType.RECHARGE, "bad-scale",
                new BigDecimal("0.00001"), "bad-scale-idem", null, null)));
        WalletPostingResult recharge = postLedger(user, WalletTransactionType.RECHARGE,
                "1.0000", "reject-recharge", "reject-idem-1", null);
        assertError(WalletErrorCode.INSUFFICIENT_AVAILABLE_BALANCE, () -> postLedger(
                user, WalletTransactionType.FREEZE, "1.0001", "reject-freeze", "reject-idem-2", null));
        WalletPostingResult freeze = postLedger(user, WalletTransactionType.FREEZE,
                "1.0000", "reject-freeze-ok", "reject-idem-3", null);
        assertError(WalletErrorCode.INVALID_TRANSACTION_REFERENCE, () -> postLedger(
                user, WalletTransactionType.DEBIT, "0.5000", "reject-debit", "reject-idem-4", null));
        postLedger(user, WalletTransactionType.DEBIT,
                "1.0000", "reject-debit-ok", "reject-idem-5", freeze.transactionNo());
        assertError(WalletErrorCode.TRANSACTION_REFERENCE_EXCEEDED, () -> postLedger(
                user, WalletTransactionType.UNFREEZE, "0.0001", "reject-over", "reject-idem-6",
                freeze.transactionNo()));
        assertError(WalletErrorCode.IDEMPOTENCY_CONFLICT, () -> walletLedger.post(new WalletPostingCommand(
                user.userId(), "CNY", WalletTransactionType.RECHARGE, "reject-recharge",
                new BigDecimal("2.0000"), "reject-idem-1", null, "different amount")));

        assertEquals(3, jdbcTemplate.queryForObject("select count(*) from wallet_transaction", Integer.class));
        assertEquals(new BigDecimal("0.0000"), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where user_id = ?", BigDecimal.class, user.userId()));
        assertNotNull(recharge.transactionNo());
    }

    @Test
    void usersOnlySeeTheirTransactionsWhileAdminCanFilterAll() throws Exception {
        UserSession first = userSession("ledger_owner_one");
        UserSession second = userSession("ledger_owner_two");
        AdminSession admin = adminSession("ledger_query_admin");
        openedAccountId(first, "CNY", "ledger-owner-one-open");
        openedAccountId(second, "CNY", "ledger-owner-two-open");
        WalletPostingResult firstTransaction = postLedger(first, WalletTransactionType.RECHARGE,
                "1.0000", "owner-one", "owner-idem-1", null);
        WalletPostingResult secondTransaction = postLedger(second, WalletTransactionType.RECHARGE,
                "2.0000", "owner-two", "owner-idem-2", null);

        mockMvc.perform(get("/api/wallet/transactions/{transactionNo}", secondTransaction.transactionNo())
                        .session(first.session()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("WALLET_TRANSACTION_NOT_FOUND"));
        mockMvc.perform(get("/api/wallet/transactions").session(first.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].transactionNo").value(firstTransaction.transactionNo()));
        mockMvc.perform(get("/admin-api/wallet/transactions")
                        .session(admin.session())
                        .param("userId", second.userId().toString())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].transactionNo").value(secondTransaction.transactionNo()));
        mockMvc.perform(get("/admin-api/wallet/transactions/{transactionNo}", firstTransaction.transactionNo())
                        .session(admin.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(first.userId()));
    }

    @Test
    void frozenAccountRejectsPostingWithoutCreatingTransaction() throws Exception {
        AdminSession admin = adminSession("ledger_frozen_admin");
        long accountId = openedAccountId(admin.asUser(), "CNY", "ledger-frozen-open");
        changeStatus(admin, accountId, "FROZEN", 0, "测试冻结")
                .andExpect(status().isOk());

        assertError(WalletErrorCode.ACCOUNT_UNAVAILABLE, () -> postLedger(
                admin.asUser(), WalletTransactionType.RECHARGE, "1.0000",
                "frozen-recharge", "frozen-idem", null));

        assertAccount(accountId, "0.0000", "0.0000", 1L);
        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from wallet_transaction", Integer.class));
    }

    @Test
    void missingLedgerTableRollsBackAccountMutation() throws Exception {
        UserSession user = userSession("ledger_rollback_user");
        long accountId = openedAccountId(user, "CNY", "ledger-rollback-open");
        jdbcTemplate.execute("drop table wallet_transaction");

        assertThrows(RuntimeException.class, () -> postLedger(
                user, WalletTransactionType.RECHARGE, "5.0000",
                "rollback-recharge", "rollback-idem", null));

        assertAccount(accountId, "0.0000", "0.0000", 0L);
    }

    @Test
    void concurrentIdenticalPostingChangesBalanceOnlyOnce() throws Exception {
        UserSession user = userSession("ledger_concurrent_user");
        long accountId = openedAccountId(user, "CNY", "ledger-concurrent-open");
        WalletPostingCommand command = posting(
                user.userId(), WalletTransactionType.RECHARGE, "3.0000",
                "concurrent-recharge", "concurrent-idem", null);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<WalletPostingResult>> futures = List.of(
                    executor.submit(() -> concurrentPost(command, ready, start)),
                    executor.submit(() -> concurrentPost(command, ready, start)));
            ready.await();
            start.countDown();
            WalletPostingResult first = futures.get(0).get();
            WalletPostingResult second = futures.get(1).get();

            assertEquals(first.transactionNo(), second.transactionNo());
            assertEquals(1, (first.replayed() ? 1 : 0) + (second.replayed() ? 1 : 0));
            assertAccount(accountId, "3.0000", "0.0000", 1L);
            assertEquals(1, jdbcTemplate.queryForObject(
                    "select count(*) from wallet_transaction", Integer.class));
        } finally {
            executor.shutdownNow();
        }
    }

    private WalletPostingResult concurrentPost(
            WalletPostingCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return walletLedger.post(command);
    }

    private WalletPostingResult postLedger(
            UserSession user,
            WalletTransactionType type,
            String amount,
            String bizNo,
            String idempotencyKey,
            String reference) {
        return walletLedger.post(posting(user.userId(), type, amount, bizNo, idempotencyKey, reference));
    }

    private static WalletPostingCommand posting(
            Long userId,
            WalletTransactionType type,
            String amount,
            String bizNo,
            String idempotencyKey,
            String reference) {
        return new WalletPostingCommand(
                userId,
                "cny",
                type,
                bizNo,
                new BigDecimal(amount),
                idempotencyKey,
                reference,
                "integration test");
    }

    private void assertError(WalletErrorCode errorCode, Runnable action) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(errorCode, exception.errorCode());
    }

    private void assertAccount(long accountId, String available, String frozen, long version) {
        assertEquals(new BigDecimal(available), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(new BigDecimal(frozen), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(version, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private AdminSession adminSession(String username) throws Exception {
        UserSession user = userSession(username);
        grantAdminRole(username);
        return new AdminSession(user.userId(), user.session(), user.csrfToken());
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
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

    private long openedAccountId(UserSession user, String currency, String requestId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/wallet/accounts")
                        .session(user.session())
                        .header("X-CSRF-TOKEN", user.csrfToken())
                        .header("X-Request-Id", requestId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"%s"}
                                """.formatted(currency)))
                .andExpect(status().isCreated())
                .andReturn();
        Number accountId = JsonPath.read(result.getResponse().getContentAsString(), "$.data.id");
        return accountId.longValue();
    }

    private org.springframework.test.web.servlet.ResultActions changeStatus(
            AdminSession admin,
            long accountId,
            String targetStatus,
            long version,
            String reason) throws Exception {
        return mockMvc.perform(patch("/admin-api/wallet/accounts/{accountId}/status", accountId)
                .session(admin.session())
                .header("X-CSRF-TOKEN", admin.csrfToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status":"%s","version":%d,"reason":"%s"}
                        """.formatted(targetStatus, version, reason)));
    }

    private void grantAdminRole(String username) {
        assertEquals(1, jdbcTemplate.update("""
                insert into sys_user_role (user_id, role_id, created_at)
                select u.id, r.id, current_timestamp from sys_user u
                join sys_role r on r.role_code = 'ADMIN' where u.username = ?
                """, username));
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record AdminSession(Long userId, MockHttpSession session, String csrfToken) {
        UserSession asUser() {
            return new UserSession(userId, session, csrfToken);
        }
    }
}
