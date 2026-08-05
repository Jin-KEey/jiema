package com.apistation.order;

import com.apistation.order.internal.application.OrderTimeoutJob;
import com.apistation.order.internal.application.OrderTimeoutRunResult;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletTransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
class OrderTimeoutIntegrationTests {

    private final JdbcTemplate jdbcTemplate;
    private final WalletLedger walletLedger;
    private final OrderTimeoutJob timeoutJob;

    @Autowired
    OrderTimeoutIntegrationTests(
            JdbcTemplate jdbcTemplate,
            WalletLedger walletLedger,
            OrderTimeoutJob timeoutJob) {
        this.jdbcTemplate = jdbcTemplate;
        this.walletLedger = walletLedger;
        this.timeoutJob = timeoutJob;
    }

    @Test
    void stableKeysetPagingExpiresEveryDueCreatedOrderAndHonorsRunLimit() {
        Fixture fixture = fixture("timeout_page");
        List<String> orderNumbers = new ArrayList<>();
        for (int index = 1; index <= 5; index++) {
            orderNumbers.add(insertFrozenOrder(
                    fixture,
                    "SO-PAGE-" + index,
                    LocalDateTime.now().minusMinutes(5),
                    new BigDecimal("2.0000")));
        }

        assertEquals(new OrderTimeoutRunResult(3, 3, 0, 0), timeoutJob.runOnce(2, 3));
        assertEquals(3, statusCount("EXPIRED"));
        assertEquals(new OrderTimeoutRunResult(2, 2, 0, 0), timeoutJob.runOnce(2, 10));
        assertEquals(5, statusCount("EXPIRED"));
        assertEquals(new OrderTimeoutRunResult(0, 0, 0, 0), timeoutJob.runOnce(2, 10));

        for (String orderNo : orderNumbers) {
            assertExpiredExactlyOnce(orderNo);
        }
        assertEquals(new BigDecimal("100.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(fixture.accountId()));
    }

    @Test
    void futureOrderIsUntouchedAndExpiredAllocatingOrderIsRecovered() {
        Fixture fixture = fixture("timeout_skip");
        String future = insertFrozenOrder(
                fixture, "SO-FUTURE", LocalDateTime.now().plusMinutes(10), new BigDecimal("3.0000"));
        String allocating = insertFrozenOrder(
                fixture, "SO-ALLOCATING", LocalDateTime.now().minusMinutes(1), new BigDecimal("4.0000"));
        jdbcTemplate.update(
                "update sms_order set status = 'ALLOCATING' where order_no = ?", allocating);

        assertEquals(new OrderTimeoutRunResult(1, 1, 0, 0), timeoutJob.runOnce(10, 10));
        assertEquals("CREATED", status(future));
        assertEquals("EXPIRED", status(allocating));
        assertEquals(0, expirationHistoryCount(future));
        assertEquals(1, expirationHistoryCount(allocating));
        assertEquals(0, unfreezeCount(future));
        assertEquals(1, unfreezeCount(allocating));
    }

    @Test
    void oneOrderRollbackDoesNotBlockLaterOrdersOrLeavePartialHistory() {
        Fixture fixture = fixture("timeout_rollback");
        String broken = insertFrozenOrder(
                fixture, "SO-ROLLBACK-1", LocalDateTime.now().minusMinutes(2), new BigDecimal("3.0000"));
        String healthy = insertFrozenOrder(
                fixture, "SO-ROLLBACK-2", LocalDateTime.now().minusMinutes(1), new BigDecimal("4.0000"));
        jdbcTemplate.update(
                "delete from wallet_transaction where biz_no = ? and biz_type = 'FREEZE'", broken);

        assertEquals(new OrderTimeoutRunResult(2, 1, 0, 1), timeoutJob.runOnce(1, 10));

        assertEquals("CREATED", status(broken));
        assertEquals(0, expirationHistoryCount(broken));
        assertEquals(0, unfreezeCount(broken));
        assertExpiredExactlyOnce(healthy);
        assertEquals(new OrderTimeoutRunResult(1, 0, 0, 1), timeoutJob.runOnce(10, 10));
        assertEquals(0, expirationHistoryCount(broken));
    }

    @Test
    void concurrentScansCreateOneTransitionHistoryAndUnfreeze() throws Exception {
        Fixture fixture = fixture("timeout_concurrent");
        String orderNo = insertFrozenOrder(
                fixture, "SO-CONCURRENT", LocalDateTime.now().minusMinutes(1), new BigDecimal("6.0000"));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<OrderTimeoutRunResult>> futures = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return timeoutJob.runOnce(10, 10);
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            for (Future<OrderTimeoutRunResult> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        }

        assertExpiredExactlyOnce(orderNo);
        assertEquals(new BigDecimal("100.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(fixture.accountId()));
    }

    private Fixture fixture(String username) {
        jdbcTemplate.update("""
                insert into sys_user (
                    username, password_hash, nickname, user_type, status, real_name_status,
                    login_failed_count, version, deleted, created_at, updated_at)
                values (?, 'not-used', 'Timeout test', 'USER', 'ACTIVE', 'UNVERIFIED',
                    0, 0, false, current_timestamp, current_timestamp)
                """, username);
        Long userId = jdbcTemplate.queryForObject(
                "select id from sys_user where username = ?", Long.class, username);
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values ('CN', 'China', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, sort_no, status, version, deleted, created_at, updated_at)
                values ('TIMEOUT', 'Timeout', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = 'CN'", Long.class);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = 'TIMEOUT'", Long.class);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, sort_no, status, version, deleted, created_at, updated_at)
                values ('TIMEOUT-SKU', ?, ?, 'ANY', 10.0000, 'CNY', 1200, 0,
                    'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """, countryId, serviceId);
        Long skuId = jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = 'TIMEOUT-SKU'", Long.class);
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 100.0000, 0.0000, 'ACTIVE', 0,
                    current_timestamp, current_timestamp)
                """, userId);
        Long accountId = jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ? and currency = 'CNY'",
                Long.class,
                userId);
        return new Fixture(userId, skuId, accountId);
    }

    private String insertFrozenOrder(
            Fixture fixture,
            String orderNo,
            LocalDateTime expiresAt,
            BigDecimal amount) {
        LocalDateTime createdAt = expiresAt.minusMinutes(20);
        jdbcTemplate.update("""
                insert into sms_order (
                    order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, currency, status,
                    idempotency_key, expires_at, version, created_at, updated_at)
                values (?, ?, ?, 'CN', 'TIMEOUT', 'Timeout', ?, 'CNY', 'CREATED', ?, ?, 0, ?, ?)
                """,
                orderNo,
                fixture.userId(),
                fixture.skuId(),
                amount,
                "idem-" + orderNo,
                expiresAt,
                createdAt,
                createdAt);
        Long orderId = jdbcTemplate.queryForObject(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        jdbcTemplate.update("""
                insert into sms_order_status_log (
                    order_id, order_no, from_status, to_status, reason_code, reason_message,
                    operator_type, operator_id, trace_id, created_at)
                values (?, ?, null, 'CREATED', 'ORDER_CREATED', 'test fixture',
                    'USER', ?, null, ?)
                """, orderId, orderNo, fixture.userId(), createdAt);
        walletLedger.post(new WalletPostingCommand(
                fixture.userId(),
                "CNY",
                WalletTransactionType.FREEZE,
                orderNo,
                amount,
                "ORDER:FREEZE:" + orderNo,
                null,
                "Timeout test freeze"));
        return orderNo;
    }

    private void assertExpiredExactlyOnce(String orderNo) {
        assertEquals("EXPIRED", status(orderNo));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "select version from sms_order where order_no = ?", Long.class, orderNo));
        assertEquals(1, expirationHistoryCount(orderNo));
        assertEquals("SYSTEM", jdbcTemplate.queryForObject(
                "select operator_type from sms_order_status_log "
                        + "where order_no = ? and reason_code = 'ORDER_EXPIRED'",
                String.class,
                orderNo));
        assertEquals(1, unfreezeCount(orderNo));
    }

    private int statusCount(String status) {
        return jdbcTemplate.queryForObject(
                "select count(*) from sms_order where status = ?", Integer.class, status);
    }

    private String status(String orderNo) {
        return jdbcTemplate.queryForObject(
                "select status from sms_order where order_no = ?", String.class, orderNo);
    }

    private int expirationHistoryCount(String orderNo) {
        return jdbcTemplate.queryForObject(
                "select count(*) from sms_order_status_log "
                        + "where order_no = ? and reason_code = 'ORDER_EXPIRED'",
                Integer.class,
                orderNo);
    }

    private int unfreezeCount(String orderNo) {
        return jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction "
                        + "where biz_no = ? and biz_type = 'UNFREEZE'",
                Integer.class,
                orderNo);
    }

    private BigDecimal available(Long accountId) {
        return jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId);
    }

    private BigDecimal frozen(Long accountId) {
        return jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId);
    }

    private record Fixture(Long userId, Long skuId, Long accountId) {
    }
}
