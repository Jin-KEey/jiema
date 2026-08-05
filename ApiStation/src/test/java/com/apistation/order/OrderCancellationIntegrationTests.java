package com.apistation.order;

import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.CancelOrderResult;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.OrderCreationService;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
@Sql(
        scripts = {
                "/sql/order-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/order-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/order-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class OrderCancellationIntegrationTests {

    private static final String PASSWORD = "StrongPass123!";

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbcTemplate;
    private final OrderCreationService orderCreationService;
    private final OrderCancellationService orderCancellationService;
    private final OrderFunds orderFunds;

    @Autowired
    OrderCancellationIntegrationTests(
            MockMvc mockMvc,
            JdbcTemplate jdbcTemplate,
            OrderCreationService orderCreationService,
            OrderCancellationService orderCancellationService,
            OrderFunds orderFunds) {
        this.mockMvc = mockMvc;
        this.jdbcTemplate = jdbcTemplate;
        this.orderCreationService = orderCreationService;
        this.orderCancellationService = orderCancellationService;
        this.orderFunds = orderFunds;
    }

    @Test
    void cancelRequiresAuthenticationCsrfAndBoundedBodyWithoutSideEffects() throws Exception {
        UserSession owner = userSession("order_cancel_security");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-SECURITY");
        AnonymousSession anonymous = anonymousSession();

        mockMvc.perform(post("/api/orders/{orderNo}/cancel", fixture.orderNo())
                        .session(anonymous.session())
                        .header("X-CSRF-TOKEN", anonymous.csrfToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody(0, "anonymous")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        mockMvc.perform(post("/api/orders/{orderNo}/cancel", fixture.orderNo())
                        .session(owner.session())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cancelBody(0, "without csrf")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        postCancel(owner, fixture.orderNo(), -1, "invalid version", "cancel-invalid-version")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        postCancel(owner, fixture.orderNo(), 0, " ", "cancel-blank-reason")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));
        postCancel(owner, fixture.orderNo(), 0, "x".repeat(201), "cancel-long-reason")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_FAILED"));

        assertEquals("CREATED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals(1, countWhere("sms_order_status_log", "order_no", fixture.orderNo()));
        assertEquals(1, countWhere("wallet_transaction", "biz_no", fixture.orderNo()));
        assertBalances(fixture.accountId(), "7.0000", "3.0000", 1L);
    }

    @Test
    void ownerCancellationPersistsStateHistoryAndUnfreezeAndReturnsSafeView() throws Exception {
        UserSession owner = userSession("order_cancel_owner");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-OWNER");

        postCancel(owner, fixture.orderNo(), 0, "  No longer needed  ", "cancel-owner-trace")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderNo").value(fixture.orderNo()))
                .andExpect(jsonPath("$.data.userId").value(owner.userId()))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelledAt").isNotEmpty())
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.id").doesNotExist())
                .andExpect(jsonPath("$.data.idempotencyKey").doesNotExist())
                .andExpect(jsonPath("$.data.providerCost").doesNotExist())
                .andExpect(jsonPath("$.data.currentProviderId").doesNotExist())
                .andExpect(jsonPath("$.data.failureMessage").doesNotExist());

        assertEquals("CANCELLED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from sms_order where order_no = ?", Long.class, fixture.orderNo()));
        assertNotNull(jdbcTemplate.queryForObject(
                "select cancelled_at from sms_order where order_no = ?", Object.class, fixture.orderNo()));
        assertEquals("CREATED", stringValue(
                "select from_status from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals("CANCELLED", stringValue(
                "select to_status from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals("No longer needed", stringValue(
                "select reason_message from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals("USER", stringValue(
                "select operator_type from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals(owner.userId(), jdbcTemplate.queryForObject(
                "select operator_id from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                Long.class,
                fixture.orderNo()));
        assertEquals("cancel-owner-trace", stringValue(
                "select trace_id from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals(2, countWhere("sms_order_status_log", "order_no", fixture.orderNo()));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertEquals(freezeTransactionNo(fixture.orderNo()), stringValue(
                "select reference_transaction_no from wallet_transaction where biz_no = ? and biz_type = 'UNFREEZE'",
                fixture.orderNo()));
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
    }

    @Test
    void foreignStaleAndTerminalCancellationsAreStableConflictsWithoutWrites() throws Exception {
        UserSession owner = userSession("order_cancel_isolated_owner");
        UserSession intruder = userSession("order_cancel_isolated_other");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-ISOLATED");

        postCancel(intruder, fixture.orderNo(), 0, "not mine", "cancel-foreign")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        postCancel(owner, fixture.orderNo(), 1, "stale", "cancel-stale")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_STATE_CONFLICT"));
        assertEquals(1, jdbcTemplate.update(
                "update sms_order set status = 'COMPLETED' where order_no = ?", fixture.orderNo()));
        postCancel(owner, fixture.orderNo(), 0, "too late", "cancel-invalid-state")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_CANCELLABLE"));

        assertEquals("COMPLETED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals(1, countWhere("sms_order_status_log", "order_no", fixture.orderNo()));
        assertEquals(0, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertBalances(fixture.accountId(), "7.0000", "3.0000", 1L);
    }

    @Test
    void repeatedCancellationIsIdempotentEvenWhenReplayCarriesOldVersion() throws Exception {
        UserSession owner = userSession("order_cancel_replay");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-REPLAY");

        postCancel(owner, fixture.orderNo(), 0, "first", "cancel-first")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        postCancel(owner, fixture.orderNo(), 0, "retry should not overwrite", "cancel-retry")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.version").value(1));

        assertEquals(2, countWhere("sms_order_status_log", "order_no", fixture.orderNo()));
        assertEquals("first", stringValue(
                "select reason_message from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                fixture.orderNo()));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertEquals(0, transactionCount(fixture.orderNo(), "DEBIT"));
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
    }

    @Test
    void twoConcurrentCancellationsProduceOneTransitionAndOneUnfreeze() throws Exception {
        UserSession owner = userSession("order_cancel_concurrent");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-CONCURRENT");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<CancelOrderResult> first = executor.submit(() -> cancelAfterBarrier(
                    fixture, "first", ready, start));
            Future<CancelOrderResult> second = executor.submit(() -> cancelAfterBarrier(
                    fixture, "second", ready, start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            CancelOrderResult firstResult = first.get(15, TimeUnit.SECONDS);
            CancelOrderResult secondResult = second.get(15, TimeUnit.SECONDS);
            int changed = (firstResult.cancelledNow() ? 1 : 0)
                    + (secondResult.cancelledNow() ? 1 : 0);
            assertEquals(1, changed);
        } finally {
            executor.shutdownNow();
        }

        assertEquals("CANCELLED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                Integer.class,
                fixture.orderNo()));
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
    }

    @Test
    void cancellationAndDebitRaceAllowsExactlyOneFreezeConsumer() throws Exception {
        UserSession owner = userSession("order_cancel_debit_race");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-DEBIT-RACE");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        RaceOutcome cancelOutcome;
        RaceOutcome debitOutcome;
        try {
            Future<RaceOutcome> cancel = executor.submit(() -> raceOperation(
                    () -> orderCancellationService.cancel(command(fixture, 0, "race cancel")),
                    ready,
                    start));
            Future<RaceOutcome> debit = executor.submit(() -> raceOperation(
                    () -> orderFunds.debit(fixture.orderNo()),
                    ready,
                    start));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            cancelOutcome = cancel.get(15, TimeUnit.SECONDS);
            debitOutcome = debit.get(15, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, (cancelOutcome.succeeded() ? 1 : 0) + (debitOutcome.succeeded() ? 1 : 0));
        assertEquals(2, countWhere("wallet_transaction", "biz_no", fixture.orderNo()));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE")
                + transactionCount(fixture.orderNo(), "DEBIT"));
        assertBalances(fixture.accountId(),
                cancelOutcome.succeeded() ? "10.0000" : "7.0000",
                "0.0000",
                2L);
        if (cancelOutcome.succeeded()) {
            assertEquals("CANCELLED", stringValue(
                    "select status from sms_order where order_no = ?", fixture.orderNo()));
            assertEquals("ORDER_FUNDS_STATE_CONFLICT", debitOutcome.errorCode());
            assertEquals(1, cancellationHistoryCount(fixture.orderNo()));
        } else {
            assertEquals("CREATED", stringValue(
                    "select status from sms_order where order_no = ?", fixture.orderNo()));
            assertEquals("ORDER_FUNDS_STATE_CONFLICT", cancelOutcome.errorCode());
            assertEquals(0, cancellationHistoryCount(fixture.orderNo()));
        }
    }

    @Test
    void fundsConflictAndHistoryStorageFailureRollBackCancellationState() throws Exception {
        UserSession owner = userSession("order_cancel_rollback");
        Fixture fixture = fixture(owner, "10.0000", "3.0000", "CANCEL-ROLLBACK");
        orderFunds.debit(fixture.orderNo());

        BusinessException fundsConflict = assertThrows(
                BusinessException.class,
                () -> orderCancellationService.cancel(command(fixture, 0, "after debit")));
        assertEquals(OrderErrorCode.FUNDS_STATE_CONFLICT, fundsConflict.errorCode());
        assertEquals("CREATED", stringValue(
                "select status from sms_order where order_no = ?", fixture.orderNo()));
        assertEquals(0, cancellationHistoryCount(fixture.orderNo()));
        assertEquals(0, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertBalances(fixture.accountId(), "7.0000", "0.0000", 2L);

        UserSession secondOwner = userSession("order_cancel_history_failure");
        Fixture second = secondFixture(secondOwner, "10.0000", "3.0000", "CANCEL-HISTORY-FAIL");
        jdbcTemplate.execute("drop table sms_order_status_log");

        assertThrows(
                RuntimeException.class,
                () -> orderCancellationService.cancel(command(second, 0, "history fails")));
        assertEquals("CREATED", stringValue(
                "select status from sms_order where order_no = ?", second.orderNo()));
        assertEquals(0, transactionCount(second.orderNo(), "UNFREEZE"));
        assertBalances(second.accountId(), "7.0000", "3.0000", 1L);
    }

    private CancelOrderResult cancelAfterBarrier(
            Fixture fixture,
            String reason,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        return orderCancellationService.cancel(command(fixture, 0, reason));
    }

    private RaceOutcome raceOperation(
            ThrowingOperation operation,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            operation.run();
            return new RaceOutcome(true, null);
        } catch (BusinessException exception) {
            return new RaceOutcome(false, exception.errorCode().code());
        }
    }

    private UserSession userSession(String username) throws Exception {
        long userId = register(username);
        MockHttpSession session = loginSession(username);
        return new UserSession(userId, session, csrfToken(session));
    }

    private AnonymousSession anonymousSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf"))
                .andExpect(status().isOk())
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.data.token");
        return new AnonymousSession(session, token);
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

    private Fixture fixture(
            UserSession owner,
            String available,
            String price,
            String skuCode) {
        MasterData master = insertMasterData();
        return createFixture(owner, available, price, skuCode, master);
    }

    private Fixture secondFixture(
            UserSession owner,
            String available,
            String price,
            String skuCode) {
        MasterData master = new MasterData(
                jdbcTemplate.queryForObject(
                        "select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject(
                        "select id from product_service where service_code = 'TELEGRAM'", Long.class));
        return createFixture(owner, available, price, skuCode, master);
    }

    private Fixture createFixture(
            UserSession owner,
            String available,
            String price,
            String skuCode,
            MasterData master) {
        long skuId = insertSku(master, skuCode, price);
        long accountId = insertWallet(owner.userId(), available);
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                owner.userId(),
                skuId,
                "create-" + skuCode,
                "127.0.0.1",
                "create-" + skuCode));
        return new Fixture(owner.userId(), accountId, created.order().orderNo());
    }

    private MasterData insertMasterData() {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', 'China', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values ('TELEGRAM', 'Telegram', 'Telegram', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """);
        return new MasterData(
                jdbcTemplate.queryForObject(
                        "select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject(
                        "select id from product_service where service_code = 'TELEGRAM'", Long.class));
    }

    private long insertSku(MasterData master, String skuCode, String price) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', ?, 'CNY', 1200, null, 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, master.countryId(), master.serviceId(), new BigDecimal(price));
        return jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
    }

    private long insertWallet(Long userId, String availableBalance) {
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', ?, 0.0000, 'ACTIVE', 0, current_timestamp, current_timestamp)
                """, userId, new BigDecimal(availableBalance));
        return jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
    }

    private ResultActions postCancel(
            UserSession user,
            String orderNo,
            long version,
            String reason,
            String requestId) throws Exception {
        return mockMvc.perform(post("/api/orders/{orderNo}/cancel", orderNo)
                .session(user.session())
                .header("X-CSRF-TOKEN", user.csrfToken())
                .header("X-Request-Id", requestId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cancelBody(version, reason)));
    }

    private static String cancelBody(long version, String reason) {
        return """
                {"version":%d,"reason":"%s"}
                """.formatted(version, reason);
    }

    private CancelOrderCommand command(Fixture fixture, long version, String reason) {
        return new CancelOrderCommand(
                fixture.userId(), fixture.orderNo(), version, reason, "service-cancel");
    }

    private String freezeTransactionNo(String orderNo) {
        return stringValue(
                "select transaction_no from wallet_transaction where biz_no = ? and biz_type = 'FREEZE'",
                orderNo);
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = ?",
                Integer.class,
                orderNo,
                type);
    }

    private int cancellationHistoryCount(String orderNo) {
        return jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log where order_no = ? and reason_code = 'USER_CANCELLED'",
                Integer.class,
                orderNo);
    }

    private void assertBalances(long accountId, String available, String frozen, long version) {
        assertEquals(new BigDecimal(available), jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(new BigDecimal(frozen), jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?", BigDecimal.class, accountId));
        assertEquals(version, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private String stringValue(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, String.class, argument);
    }

    private int countWhere(String table, String column, Object value) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ?",
                Integer.class,
                value);
    }

    @FunctionalInterface
    private interface ThrowingOperation {
        Object run();
    }

    private record UserSession(Long userId, MockHttpSession session, String csrfToken) {
    }

    private record AnonymousSession(MockHttpSession session, String csrfToken) {
    }

    private record MasterData(Long countryId, Long serviceId) {
    }

    private record Fixture(Long userId, long accountId, String orderNo) {
    }

    private record RaceOutcome(boolean succeeded, String errorCode) {
    }
}
