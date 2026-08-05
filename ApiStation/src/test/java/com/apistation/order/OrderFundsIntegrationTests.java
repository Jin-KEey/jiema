package com.apistation.order;

import com.apistation.auth.internal.application.RegisterUserCommand;
import com.apistation.auth.internal.application.UserRegistrationService;
import com.apistation.common.api.error.BusinessException;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFundResult;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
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
class OrderFundsIntegrationTests {

    private final UserRegistrationService registrationService;
    private final OrderCreationService orderCreationService;
    private final OrderFunds orderFunds;
    private final JdbcTemplate jdbcTemplate;

    @Autowired
    OrderFundsIntegrationTests(
            UserRegistrationService registrationService,
            OrderCreationService orderCreationService,
            OrderFunds orderFunds,
            JdbcTemplate jdbcTemplate) {
        this.registrationService = registrationService;
        this.orderCreationService = orderCreationService;
        this.orderFunds = orderFunds;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Test
    void debitConsumesTheFullFreezeAndExactRetryIsIdempotent() {
        Fixture fixture = fixture("10.0000", "3.0000");

        OrderFundResult first = orderFunds.debit(fixture.orderNo());
        OrderFundResult replay = orderFunds.debit(fixture.orderNo());

        assertTrue(first.applied());
        assertFalse(first.replayed());
        assertTrue(replay.replayed());
        assertEquals(first.transactionNo(), replay.transactionNo());
        assertBalances(fixture.accountId(), "7.0000", "0.0000", 2L);
        assertEquals(2, count("wallet_transaction"));
        assertEquals(freezeTransactionNo(fixture.orderNo()), jdbcTemplate.queryForObject(
                "select reference_transaction_no from wallet_transaction where biz_type = 'DEBIT' and biz_no = ?",
                String.class,
                fixture.orderNo()));
    }

    @Test
    void unfreezeRestoresAvailableBalanceAndExactRetryIsIdempotent() {
        Fixture fixture = fixture("10.0000", "3.0000");

        OrderFundResult first = orderFunds.unfreeze(fixture.orderNo());
        OrderFundResult replay = orderFunds.unfreeze(fixture.orderNo());

        assertFalse(first.replayed());
        assertTrue(replay.replayed());
        assertEquals(first.transactionNo(), replay.transactionNo());
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 2L);
        assertEquals(2, count("wallet_transaction"));
    }

    @Test
    void refundAfterDebitRestoresAvailableBalanceAndCannotDuplicate() {
        Fixture fixture = fixture("10.0000", "3.0000");
        OrderFundResult debit = orderFunds.debit(fixture.orderNo());

        OrderFundResult first = orderFunds.refund(fixture.orderNo());
        OrderFundResult replay = orderFunds.refund(fixture.orderNo());

        assertFalse(first.replayed());
        assertTrue(replay.replayed());
        assertEquals(first.transactionNo(), replay.transactionNo());
        assertEquals(debit.transactionNo(), first.referenceTransactionNo());
        assertBalances(fixture.accountId(), "10.0000", "0.0000", 3L);
        assertEquals(3, count("wallet_transaction"));
    }

    @Test
    void concurrentDebitAndUnfreezeAllowOnlyOneFreezeConsumer() throws Exception {
        Fixture fixture = fixture("10.0000", "3.0000");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = List.of(
                    executor.submit(() -> concurrentFunds(
                            () -> orderFunds.debit(fixture.orderNo()), ready, start)),
                    executor.submit(() -> concurrentFunds(
                            () -> orderFunds.unfreeze(fixture.orderNo()), ready, start)));
            ready.await();
            start.countDown();
            Object first = futures.get(0).get();
            Object second = futures.get(1).get();

            long successes = List.of(first, second).stream()
                    .filter(OrderFundResult.class::isInstance)
                    .count();
            assertEquals(1L, successes);
            BusinessException failure = (BusinessException) List.of(first, second).stream()
                    .filter(BusinessException.class::isInstance)
                    .findFirst()
                    .orElseThrow();
            assertEquals(OrderErrorCode.FUNDS_STATE_CONFLICT, failure.errorCode());
            assertEquals(1, jdbcTemplate.queryForObject("""
                    select count(*) from wallet_transaction
                    where reference_transaction_no = ? and biz_type in ('DEBIT', 'UNFREEZE')
                    """, Integer.class, freezeTransactionNo(fixture.orderNo())));
            assertEquals(new BigDecimal("0.0000"), balance(fixture.accountId(), "frozen_balance"));
            assertEquals(2, count("wallet_transaction"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentDifferentOrdersCannotReserveMoreThanAvailable() throws Exception {
        Long userId = registerUser();
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-CONTENDED", "4.0000", 5);
        long accountId = insertWallet(userId, "5.0000");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = List.of(
                    executor.submit(() -> concurrentCreate(
                            new CreateOrderCommand(userId, skuId, "order-a", null, "fund-race-a"),
                            ready,
                            start)),
                    executor.submit(() -> concurrentCreate(
                            new CreateOrderCommand(userId, skuId, "order-b", null, "fund-race-b"),
                            ready,
                            start)));
            ready.await();
            start.countDown();
            Object first = futures.get(0).get();
            Object second = futures.get(1).get();

            assertEquals(1L, List.of(first, second).stream()
                    .filter(CreateOrderResult.class::isInstance)
                    .count());
            BusinessException failure = (BusinessException) List.of(first, second).stream()
                    .filter(BusinessException.class::isInstance)
                    .findFirst()
                    .orElseThrow();
            assertEquals(OrderErrorCode.INSUFFICIENT_BALANCE, failure.errorCode());
            assertBalances(accountId, "1.0000", "4.0000", 1L);
            assertEquals(1, count("sms_order"));
            assertEquals(1, count("sms_order_status_log"));
            assertEquals(1, count("wallet_transaction"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void freezeStorageFailureRollsBackOrderHistoryAndBalance() {
        Long userId = registerUser();
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-ROLLBACK-FUNDS", "3.0000", null);
        long accountId = insertWallet(userId, "10.0000");
        jdbcTemplate.execute("drop table wallet_transaction");

        assertThrows(RuntimeException.class, () -> orderCreationService.create(
                new CreateOrderCommand(userId, skuId, "rollback-funds", null, "fund-rollback")));

        assertEquals(0, count("sms_order"));
        assertEquals(0, count("sms_order_status_log"));
        assertBalances(accountId, "10.0000", "0.0000", 0L);
    }

    @Test
    void zeroPriceOrderCreatesNoFinancialTransaction() {
        Fixture fixture = fixture("0.0000", "0.0000");

        assertEquals(1, count("sms_order"));
        assertEquals(1, count("sms_order_status_log"));
        assertEquals(0, count("wallet_transaction"));
        assertBalances(fixture.accountId(), "0.0000", "0.0000", 0L);
        assertFalse(orderFunds.debit(fixture.orderNo()).applied());
        assertFalse(orderFunds.unfreeze(fixture.orderNo()).applied());
        assertFalse(orderFunds.refund(fixture.orderNo()).applied());
    }

    private Object concurrentFunds(
            FundAction action,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            return action.run();
        } catch (BusinessException exception) {
            return exception;
        }
    }

    private Object concurrentCreate(
            CreateOrderCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            return orderCreationService.create(command);
        } catch (BusinessException exception) {
            return exception;
        }
    }

    private Fixture fixture(String balance, String price) {
        Long userId = registerUser();
        MasterData master = insertMasterData();
        long skuId = insertSku(master, "SKU-FUNDS", price, 5);
        long accountId = insertWallet(userId, balance);
        CreateOrderResult result = orderCreationService.create(new CreateOrderCommand(
                userId, skuId, "fixture-order", "127.0.0.1", "fixture-funds"));
        return new Fixture(userId, skuId, accountId, result.order().orderNo());
    }

    private Long registerUser() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return registrationService.register(new RegisterUserCommand(
                "fund_it_" + suffix.substring(0, 16),
                "StrongPass123!",
                "订单资金测试")).id();
    }

    private MasterData insertMasterData() {
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', '中国', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted, created_at, updated_at)
                values ('TELEGRAM', 'Telegram', 'Telegram', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """);
        return new MasterData(
                jdbcTemplate.queryForObject(
                        "select id from product_country where country_code = 'CN'", Long.class),
                jdbcTemplate.queryForObject(
                        "select id from product_service where service_code = 'TELEGRAM'", Long.class));
    }

    private long insertSku(
            MasterData master,
            String skuCode,
            String price,
            Integer dailyLimit) {
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', ?, 'CNY', 1200, ?, 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, master.countryId(), master.serviceId(), new BigDecimal(price), dailyLimit);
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

    private void assertBalances(
            long accountId,
            String available,
            String frozen,
            long version) {
        assertEquals(new BigDecimal(available), balance(accountId, "available_balance"));
        assertEquals(new BigDecimal(frozen), balance(accountId, "frozen_balance"));
        assertEquals(version, jdbcTemplate.queryForObject(
                "select version from wallet_account where id = ?", Long.class, accountId));
    }

    private BigDecimal balance(long accountId, String column) {
        return jdbcTemplate.queryForObject(
                "select " + column + " from wallet_account where id = ?",
                BigDecimal.class,
                accountId);
    }

    private String freezeTransactionNo(String orderNo) {
        return jdbcTemplate.queryForObject("""
                select transaction_no from wallet_transaction
                where biz_type = 'FREEZE' and biz_no = ?
                """, String.class, orderNo);
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
    }

    @FunctionalInterface
    private interface FundAction {
        OrderFundResult run();
    }

    private record MasterData(Long countryId, Long serviceId) {
    }

    private record Fixture(Long userId, Long skuId, Long accountId, String orderNo) {
    }
}
