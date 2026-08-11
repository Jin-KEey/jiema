package com.apistation.message;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.ReceiveSmsCommand;
import com.apistation.message.api.ReceiveSmsResult;
import com.apistation.message.api.SensitiveTextProtector;
import com.apistation.message.api.SmsMessageReceiver;
import com.apistation.provider.internal.application.CustomerOrderReceptionQueryService;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletTransactionType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Sql(
        scripts = {
                "/sql/order-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/order-schema.sql",
                "/sql/message-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(
        scripts = "/sql/order-cleanup.sql",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class MessageReceiptIntegrationTests {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final String CONTENT = "您的验证码是 654321";

    private final JdbcTemplate jdbcTemplate;
    private final WalletLedger walletLedger;
    private final SmsMessageReceiver messageReceiver;
    private final SensitiveTextProtector sensitiveTextProtector;
    private final CustomerOrderReceptionQueryService receptionQueryService;

    @Autowired
    MessageReceiptIntegrationTests(
            JdbcTemplate jdbcTemplate,
            WalletLedger walletLedger,
            SmsMessageReceiver messageReceiver,
            SensitiveTextProtector sensitiveTextProtector,
            CustomerOrderReceptionQueryService receptionQueryService) {
        this.jdbcTemplate = jdbcTemplate;
        this.walletLedger = walletLedger;
        this.messageReceiver = messageReceiver;
        this.sensitiveTextProtector = sensitiveTextProtector;
        this.receptionQueryService = receptionQueryService;
    }

    @DynamicPropertySource
    static void messageProtection(DynamicPropertyRegistry registry) {
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key", () -> testKey());
    }

    @Test
    void receivesEncryptedMessageCompletesOrderAndDeduplicatesReplay() {
        Fixture fixture = fixture("message_receive", "WAITING_MESSAGE");
        ReceiveSmsCommand firstCommand = command(fixture, "EXT-MSG-1", CONTENT);

        ReceiveSmsResult first = messageReceiver.receive(firstCommand);
        ReceiveSmsResult replay = messageReceiver.receive(firstCommand);
        ReceiveSmsResult second = messageReceiver.receive(
                command(fixture, "EXT-MSG-2", "第二条短信内容"));

        assertTrue(first.accepted());
        assertFalse(first.replayed());
        assertTrue(first.orderCompletedNow());
        assertTrue(replay.replayed());
        assertFalse(replay.orderCompletedNow());
        assertFalse(second.replayed());
        assertFalse(second.orderCompletedNow());
        assertEquals("COMPLETED", orderStatus(fixture.orderNo()));
        assertEquals(1L, orderVersion(fixture.orderNo()));
        assertNotNull(value(
                "select message_received_at from sms_order where order_no = ?",
                Object.class,
                fixture.orderNo()));
        assertNotNull(value(
                "select completed_at from sms_order where order_no = ?",
                Object.class,
                fixture.orderNo()));
        assertEquals(2, messageCount(fixture.orderNo()));
        assertEquals(1, debitCount(fixture.orderNo()));
        assertEquals(1, historyCount(fixture.orderNo(), "MESSAGE_RECEIVED"));
        assertEquals(1, historyCount(fixture.orderNo(), "ORDER_COMPLETED"));
        assertEquals("SYSTEM", value(
                "select operator_type from sms_order_status_log "
                        + "where order_no = ? and reason_code = 'ORDER_COMPLETED'",
                String.class,
                fixture.orderNo()));
        assertEquals(new BigDecimal("90.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(fixture.accountId()));

        String ciphertext = value(
                "select content_ciphertext from sms_message where external_message_id = 'EXT-MSG-1'",
                String.class);
        String contentHash = value(
                "select content_hash from sms_message where external_message_id = 'EXT-MSG-1'",
                String.class);
        assertTrue(ciphertext.startsWith("v2:"));
        assertFalse(ciphertext.contains(CONTENT));
        assertFalse(ciphertext.contains("654321"));
        assertEquals(64, contentHash.length());
        assertFalse(contentHash.contains("654321"));
        assertEquals("v1", value(
                "select content_key_version from sms_message where external_message_id = 'EXT-MSG-1'",
                String.class));
        String verificationCiphertext = value(
                "select verification_code_ciphertext from sms_message "
                        + "where external_message_id = 'EXT-MSG-1'",
                String.class);
        assertTrue(verificationCiphertext.startsWith("v2:"));
        assertFalse(verificationCiphertext.contains("654321"));
        assertEquals("v1", value(
                "select verification_code_key_version from sms_message "
                        + "where external_message_id = 'EXT-MSG-1'",
                String.class));
        assertEquals("短信内容已加密", value(
                "select content_masked from sms_message where external_message_id = 'EXT-MSG-1'",
                String.class));
    }

    @Test
    void receptionWindowStartsWhenMessageArrivesAndKeepsOrderFactsUntouched() {
        Fixture fixture = fixture("message_visibility", "WAITING_MESSAGE");
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        jdbcTemplate.update(
                "update sms_order set created_at = ? where order_no = ?",
                now.minusMinutes(30),
                fixture.orderNo());

        assertEquals("13800138000", receptionQueryService.getMine(
                fixture.userId(), fixture.orderNo(), 0, 20).phoneNumber());

        messageReceiver.receive(command(fixture, "EXT-MSG-VISIBILITY", CONTENT));
        jdbcTemplate.update(
                "update sms_order set message_received_at = ?, expires_at = ? where order_no = ?",
                now.minusMinutes(19),
                now.minusMinutes(1),
                fixture.orderNo());
        jdbcTemplate.update(
                "update sms_number set expires_at = ? where id = ?",
                now.minusMinutes(1),
                fixture.numberId());

        assertEquals("654321", receptionQueryService.getMine(
                fixture.userId(), fixture.orderNo(), 0, 20)
                .messages().items().getFirst().verificationCode());

        jdbcTemplate.update(
                "update sms_order set message_received_at = ? where order_no = ?",
                now.minusMinutes(20),
                fixture.orderNo());
        assertNull(receptionQueryService.getMine(
                fixture.userId(), fixture.orderNo(), 0, 20).phoneNumber());
        assertEquals(0, receptionQueryService.getMine(
                fixture.userId(), fixture.orderNo(), 0, 20).messages().totalElements());
        assertEquals(1, value(
                "select count(*) from sms_order where order_no = ?",
                Integer.class,
                fixture.orderNo()));
    }

    @Test
    void concurrentReplayProducesOneMessageHistoryAndDebit() throws Exception {
        Fixture fixture = fixture("message_concurrent", "WAITING_MESSAGE");
        ReceiveSmsCommand command = command(fixture, "EXT-MSG-CONCURRENT", CONTENT);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ReceiveSmsResult> results = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<ReceiveSmsResult>> futures = new ArrayList<>();
            for (int index = 0; index < 2; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await(5, TimeUnit.SECONDS);
                    return messageReceiver.receive(command);
                }));
            }
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            for (Future<ReceiveSmsResult> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
        }

        assertEquals(1, results.stream().filter(result -> !result.replayed()).count());
        assertEquals(1, results.stream().filter(ReceiveSmsResult::replayed).count());
        assertEquals(1, messageCount(fixture.orderNo()));
        assertEquals(1, debitCount(fixture.orderNo()));
        assertEquals(1, historyCount(fixture.orderNo(), "MESSAGE_RECEIVED"));
        assertEquals(1, historyCount(fixture.orderNo(), "ORDER_COMPLETED"));
        assertEquals("COMPLETED", orderStatus(fixture.orderNo()));
    }

    @Test
    void concurrentProviderMessageIdCollisionAcrossOrdersRollsBackLoser() throws Exception {
        Fixture firstFixture = fixture("message_unique_first", "WAITING_MESSAGE");
        Fixture secondFixture = fixture("message_unique_second", "WAITING_MESSAGE");
        Instant receivedAt = Instant.now().minusSeconds(1);
        ReceiveSmsCommand firstCommand = new ReceiveSmsCommand(
                "MOCK",
                firstFixture.externalAllocationId(),
                "EXT-MSG-SHARED",
                CONTENT,
                receivedAt);
        ReceiveSmsCommand secondCommand = new ReceiveSmsCommand(
                "MOCK",
                secondFixture.externalAllocationId(),
                "EXT-MSG-SHARED",
                CONTENT,
                receivedAt);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<ConcurrentOutcome> outcomes = new ArrayList<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<ConcurrentOutcome>> futures = List.of(
                    executor.submit(() -> receiveAfterSignal(firstCommand, ready, start)),
                    executor.submit(() -> receiveAfterSignal(secondCommand, ready, start)));
            ready.await(5, TimeUnit.SECONDS);
            start.countDown();
            for (Future<ConcurrentOutcome> future : futures) {
                outcomes.add(future.get(10, TimeUnit.SECONDS));
            }
        }

        assertEquals(1, outcomes.stream().filter(ConcurrentOutcome::accepted).count());
        assertEquals(1, outcomes.stream()
                .filter(outcome -> outcome.errorCode() == MessageErrorCode.MESSAGE_CONFLICT)
                .count());
        assertEquals(1, messageCount(firstFixture.orderNo()) + messageCount(secondFixture.orderNo()));
        assertEquals(1, debitCount(firstFixture.orderNo()) + debitCount(secondFixture.orderNo()));
        assertEquals(1, historyCount(firstFixture.orderNo(), "ORDER_COMPLETED")
                + historyCount(secondFixture.orderNo(), "ORDER_COMPLETED"));
        assertEquals(1, List.of(firstFixture, secondFixture).stream()
                .filter(fixture -> "COMPLETED".equals(orderStatus(fixture.orderNo())))
                .count());
        assertEquals(1, List.of(firstFixture, secondFixture).stream()
                .filter(fixture -> "WAITING_MESSAGE".equals(orderStatus(fixture.orderNo())))
                .count());
        assertEquals(1, List.of(firstFixture, secondFixture).stream()
                .filter(fixture -> new BigDecimal("0.0000").equals(frozen(fixture.accountId())))
                .count());
        assertEquals(1, List.of(firstFixture, secondFixture).stream()
                .filter(fixture -> new BigDecimal("10.0000").equals(frozen(fixture.accountId())))
                .count());
    }

    @Test
    void fundsFailureRollsBackOrderHistoryAndMessageAtomically() {
        Fixture fixture = fixture("message_rollback", "WAITING_MESSAGE");
        jdbcTemplate.update(
                "delete from wallet_transaction where biz_no = ? and biz_type = 'FREEZE'",
                fixture.orderNo());

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> messageReceiver.receive(command(fixture, "EXT-MSG-ROLLBACK", CONTENT)));

        assertEquals(MessageErrorCode.FUNDS_CONFLICT, exception.errorCode());
        assertEquals("WAITING_MESSAGE", orderStatus(fixture.orderNo()));
        assertEquals(0L, orderVersion(fixture.orderNo()));
        assertEquals(0, messageCount(fixture.orderNo()));
        assertEquals(0, historyCount(fixture.orderNo(), "MESSAGE_RECEIVED"));
        assertEquals(0, historyCount(fixture.orderNo(), "ORDER_COMPLETED"));
        assertEquals(new BigDecimal("90.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("10.0000"), frozen(fixture.accountId()));
    }

    @Test
    void conflictingReplayInactiveNumberAndInvalidOrderStateHaveNoExtraWrites() {
        Fixture fixture = fixture("message_conflict", "WAITING_MESSAGE");
        ReceiveSmsCommand first = command(fixture, "EXT-MSG-CONFLICT", CONTENT);
        messageReceiver.receive(first);

        BusinessException conflict = assertThrows(
                BusinessException.class,
                () -> messageReceiver.receive(command(
                        fixture, "EXT-MSG-CONFLICT", "被篡改的不同短信")));
        assertEquals(MessageErrorCode.MESSAGE_CONFLICT, conflict.errorCode());
        jdbcTemplate.update(
                "update sms_number set status = 'RELEASED' where id = ?", fixture.numberId());
        BusinessException inactive = assertThrows(
                BusinessException.class,
                () -> messageReceiver.receive(command(fixture, "EXT-MSG-INACTIVE", "另一条短信")));
        assertEquals(MessageErrorCode.NUMBER_NOT_ACTIVE, inactive.errorCode());
        assertEquals(1, messageCount(fixture.orderNo()));
        assertEquals(1, debitCount(fixture.orderNo()));
        assertEquals(1, historyCount(fixture.orderNo(), "ORDER_COMPLETED"));
    }

    @Test
    void createdOrderRejectsMessageWithoutMessageHistoryOrDebit() {
        Fixture fixture = fixture("message_not_ready", "CREATED");

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> messageReceiver.receive(command(fixture, "EXT-MSG-NOT-READY", CONTENT)));

        assertEquals(MessageErrorCode.ORDER_NOT_READY, exception.errorCode());
        assertEquals(0, messageCount(fixture.orderNo()));
        assertEquals(0, debitCount(fixture.orderNo()));
        assertEquals(0, historyCount(fixture.orderNo(), "ORDER_COMPLETED"));
        assertEquals("CREATED", orderStatus(fixture.orderNo()));
    }

    private Fixture fixture(String username, String status) {
        jdbcTemplate.update("""
                insert into sys_user (
                    username, password_hash, nickname, user_type, status, real_name_status,
                    login_failed_count, version, deleted, created_at, updated_at)
                values (?, 'not-used', 'Message test', 'USER', 'ACTIVE', 'UNVERIFIED',
                    0, 0, false, current_timestamp, current_timestamp)
                """, username);
        Long userId = value("select id from sys_user where username = ?", Long.class, username);
        if (value("select count(*) from product_country where country_code = 'CN'",
                Integer.class) == 0) {
            jdbcTemplate.update("""
                    insert into product_country (
                        country_code, name_cn, sort_no, status, version, deleted,
                        created_at, updated_at)
                    values ('CN', 'China', 0, 'ACTIVE', 0, false,
                        current_timestamp, current_timestamp)
                    """);
        }
        if (value("select count(*) from product_service where service_code = 'MESSAGE'",
                Integer.class) == 0) {
            jdbcTemplate.update("""
                    insert into product_service (
                        service_code, service_name, sort_no, status, version, deleted,
                        created_at, updated_at)
                    values ('MESSAGE', 'Message', 0, 'ACTIVE', 0, false,
                        current_timestamp, current_timestamp)
                    """);
        }
        Long countryId = value(
                "select id from product_country where country_code = 'CN'", Long.class);
        Long serviceId = value(
                "select id from product_service where service_code = 'MESSAGE'", Long.class);
        if (value("select count(*) from product_sku where sku_code = 'MESSAGE-SKU'",
                Integer.class) == 0) {
            jdbcTemplate.update("""
                    insert into product_sku (
                        sku_code, country_id, service_id, operator_code, sale_price, currency,
                        validity_seconds, sort_no, status, version, deleted, created_at, updated_at)
                    values ('MESSAGE-SKU', ?, ?, 'ANY', 10.0000, 'CNY', 1200, 0,
                        'ACTIVE', 0, false, current_timestamp, current_timestamp)
                    """, countryId, serviceId);
        }
        Long skuId = value("select id from product_sku where sku_code = 'MESSAGE-SKU'", Long.class);
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 100.0000, 0.0000, 'ACTIVE', 0,
                    current_timestamp, current_timestamp)
                """, userId);
        Long accountId = value(
                "select id from wallet_account where user_id = ?", Long.class, userId);
        if (value("select count(*) from provider where provider_code = 'MOCK'",
                Integer.class) == 0) {
            jdbcTemplate.update("""
                    insert into provider (
                        provider_code, provider_name, provider_type, priority, status,
                        health_status, version, created_at, updated_at)
                    values ('MOCK', 'Mock', 'MOCK', 1, 'ACTIVE', 'UP', 0,
                        current_timestamp, current_timestamp)
                    """);
        }
        Long providerId = value(
                "select id from provider where provider_code = 'MOCK'", Long.class);
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        String orderNo = "SO-" + username.toUpperCase(java.util.Locale.ROOT);
        jdbcTemplate.update("""
                insert into sms_order (
                    order_no, user_id, product_sku_id, country_code_snapshot,
                    service_code_snapshot, sku_name_snapshot, sale_price, currency, status,
                    idempotency_key, expires_at, version, created_at, updated_at)
                values (?, ?, ?, 'CN', 'MESSAGE', 'Message', 10.0000, 'CNY', ?, ?, ?, 0, ?, ?)
                """, orderNo, userId, skuId, status, "idem-" + username,
                now.plusMinutes(15), now.minusMinutes(5), now.minusMinutes(5));
        Long orderId = value(
                "select id from sms_order where order_no = ?", Long.class, orderNo);
        walletLedger.post(new WalletPostingCommand(
                userId,
                "CNY",
                WalletTransactionType.FREEZE,
                orderNo,
                new BigDecimal("10.0000"),
                "ORDER:FREEZE:" + orderNo,
                null,
                "Message test freeze"));
        String externalAllocationId = "EXT-ALLOC-" + username.toUpperCase(java.util.Locale.ROOT);
        ProtectedSensitiveText protectedNumber = sensitiveTextProtector.protect("13800138000");
        jdbcTemplate.update("""
                insert into sms_number (
                    order_id, provider_id, country_code, phone_number_ciphertext,
                    phone_number_key_version, phone_number_masked, phone_number_hash,
                    external_number_id, status,
                    allocated_at, expires_at, created_at, updated_at)
                values (?, ?, 'CN', ?, ?, '138****8000', ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """, orderId, providerId, protectedNumber.ciphertext(),
                protectedNumber.keyVersion(), protectedNumber.keyedHash(), externalAllocationId,
                now.minusMinutes(4), now.plusMinutes(15), now.minusMinutes(4), now.minusMinutes(4));
        Long numberId = value(
                "select id from sms_number where order_id = ?", Long.class, orderId);
        return new Fixture(userId, accountId, orderId, numberId, orderNo, externalAllocationId);
    }

    private static ReceiveSmsCommand command(
            Fixture fixture,
            String externalMessageId,
            String content) {
        return new ReceiveSmsCommand(
                "MOCK",
                fixture.externalAllocationId(),
                externalMessageId,
                content,
                Instant.now().minusSeconds(1));
    }

    private ConcurrentOutcome receiveAfterSignal(
            ReceiveSmsCommand command,
            CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await(5, TimeUnit.SECONDS);
        try {
            messageReceiver.receive(command);
            return new ConcurrentOutcome(true, null);
        } catch (BusinessException exception) {
            return new ConcurrentOutcome(false, (MessageErrorCode) exception.errorCode());
        }
    }

    private String orderStatus(String orderNo) {
        return value("select status from sms_order where order_no = ?", String.class, orderNo);
    }

    private long orderVersion(String orderNo) {
        return value("select version from sms_order where order_no = ?", Long.class, orderNo);
    }

    private int messageCount(String orderNo) {
        return value(
                "select count(*) from sms_message where order_id = "
                        + "(select id from sms_order where order_no = ?)",
                Integer.class,
                orderNo);
    }

    private int debitCount(String orderNo) {
        return value(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = 'DEBIT'",
                Integer.class,
                orderNo);
    }

    private int historyCount(String orderNo, String reasonCode) {
        return value(
                "select count(*) from sms_order_status_log where order_no = ? and reason_code = ?",
                Integer.class,
                orderNo,
                reasonCode);
    }

    private BigDecimal available(Long accountId) {
        return value(
                "select available_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId);
    }

    private BigDecimal frozen(Long accountId) {
        return value(
                "select frozen_balance from wallet_account where id = ?",
                BigDecimal.class,
                accountId);
    }

    private <T> T value(String sql, Class<T> type, Object... parameters) {
        return jdbcTemplate.queryForObject(sql, type, parameters);
    }

    private static String testKey() {
        byte[] key = new byte[32];
        for (int index = 0; index < key.length; index++) {
            key[index] = (byte) (index + 11);
        }
        return Base64.getEncoder().encodeToString(key);
    }

    private record Fixture(
            Long userId,
            Long accountId,
            Long orderId,
            Long numberId,
            String orderNo,
            String externalAllocationId) {
    }

    private record ConcurrentOutcome(
            boolean accepted,
            MessageErrorCode errorCode) {
    }
}
