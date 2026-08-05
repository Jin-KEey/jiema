package com.apistation.provider.internal.infrastructure;

import com.apistation.order.internal.application.CancelOrderCommand;
import com.apistation.order.internal.application.OrderCancellationService;
import com.apistation.order.internal.application.CreateOrderCommand;
import com.apistation.order.internal.application.CreateOrderResult;
import com.apistation.order.internal.application.OrderCreationService;
import com.apistation.order.internal.application.OrderTimeoutJob;
import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsAllocationSnapshot;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationResult;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderCapabilities;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.internal.application.SmsOrderFlowOutcome;
import com.apistation.provider.internal.application.SmsOrderFlowResult;
import com.apistation.provider.internal.application.SmsOrderFlowService;
import com.apistation.provider.internal.application.ProviderReleaseJob;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(MockOrderFlowIntegrationTests.ControlledMockConfiguration.class)
@Sql(
        scripts = {
                "/sql/order-cleanup.sql",
                "/sql/auth-registration-schema.sql",
                "/sql/order-schema.sql",
                "/sql/message-schema.sql",
                "/sql/provider-flow-schema.sql"
        },
        executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@Sql(scripts = "/sql/order-cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class MockOrderFlowIntegrationTests {

    private static final byte[] TEST_KEY = randomKey();

    private final JdbcTemplate jdbcTemplate;
    private final OrderCreationService orderCreationService;
    private final SmsOrderFlowService flowService;
    private final OrderTimeoutJob timeoutJob;
    private final OrderCancellationService cancellationService;
    private final ProviderReleaseJob releaseJob;
    private final ProviderReconciliationRepository reconciliationRepository;
    private final ScenarioControl scenarios;
    private final MeterRegistry meterRegistry;

    @Autowired
    MockOrderFlowIntegrationTests(
            JdbcTemplate jdbcTemplate,
            OrderCreationService orderCreationService,
            SmsOrderFlowService flowService,
            OrderTimeoutJob timeoutJob,
            OrderCancellationService cancellationService,
            ProviderReleaseJob releaseJob,
            ProviderReconciliationRepository reconciliationRepository,
            ScenarioControl scenarios,
            MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.orderCreationService = orderCreationService;
        this.flowService = flowService;
        this.timeoutJob = timeoutJob;
        this.cancellationService = cancellationService;
        this.releaseJob = releaseJob;
        this.reconciliationRepository = reconciliationRepository;
        this.scenarios = scenarios;
        this.meterRegistry = meterRegistry;
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("apistation.message.protection.enabled", () -> "true");
        registry.add("apistation.message.protection.encryption-key",
                () -> Base64.getEncoder().encodeToString(TEST_KEY));
        registry.add("apistation.provider.mock.message-delay", () -> "0s");
        registry.add("apistation.provider.flow.enabled", () -> "false");
        registry.add("apistation.provider.release.enabled", () -> "false");
    }

    @BeforeEach
    void resetScenario() {
        scenarios.set(MockSmsProviderScenario.SUCCESS);
    }

    @Test
    void successPersistsRealCiphertextsAndCompletesAndDebitsExactlyOnce() throws Exception {
        Fixture fixture = fixture("success");
        double acquireBefore = timerCount(
                "apistation.provider.call", "provider", "MOCK",
                "operation", "ACQUIRE_NUMBER", "outcome", "SUCCESS");
        double pullBefore = timerCount(
                "apistation.provider.call", "provider", "MOCK",
                "operation", "PULL_MESSAGES", "outcome", "SUCCESS");
        double allocationBefore = timerCount(
                "apistation.order.number.allocation", "provider", "MOCK", "outcome", "SUCCESS");
        double arrivalBefore = timerCount(
                "apistation.order.message.arrival", "provider", "MOCK", "outcome", "SUCCESS");
        double completedBefore = counterCount(
                "apistation.order.terminal", "status", "COMPLETED", "trigger", "MESSAGE");

        SmsOrderFlowResult first = flowService.execute(fixture.orderNo());
        Snapshot afterFirst = snapshot(fixture);
        SmsOrderFlowResult replay = flowService.execute(fixture.orderNo());

        assertEquals(SmsOrderFlowOutcome.COMPLETED, first.outcome());
        assertEquals("COMPLETED", status(fixture.orderNo()));
        assertEquals(List.of(
                "CREATED", "ALLOCATING", "NUMBER_ALLOCATED", "WAITING_MESSAGE",
                "MESSAGE_RECEIVED", "COMPLETED"), history(fixture.orderNo()));
        assertEquals(1, count("sms_order_provider_attempt", "order_id", fixture.orderId()));
        assertEquals("SUCCESS", text(
                "select status from sms_order_provider_attempt where order_id = ?", fixture.orderId()));
        assertTrue(text(
                "select external_product_code_snapshot from sms_order_provider_attempt where order_id = ?",
                fixture.orderId()).startsWith("MOCK-SKU-"));
        assertEquals("CNY", text(
                "select currency_snapshot from sms_order_provider_attempt where order_id = ?",
                fixture.orderId()));
        assertEquals(1, count("sms_number", "order_id", fixture.orderId()));
        String phoneCiphertext = text(
                "select phone_number_ciphertext from sms_number where order_id = ?", fixture.orderId());
        assertTrue(phoneCiphertext.startsWith("v2:"));
        assertTrue(decrypt(phoneCiphertext).startsWith(MockSmsProvider.TEST_NUMBER_PREFIX));
        assertFalse(phoneCiphertext.contains(MockSmsProvider.TEST_NUMBER_PREFIX));
        String messageCiphertext = text(
                "select content_ciphertext from sms_message where order_id = ?", fixture.orderId());
        assertTrue(messageCiphertext.startsWith("v2:"));
        assertTrue(decrypt(messageCiphertext).contains("123456"));
        assertEquals(new BigDecimal("7.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(fixture.accountId()));
        assertEquals(1, transactionCount(fixture.orderNo(), "FREEZE"));
        assertEquals(1, transactionCount(fixture.orderNo(), "DEBIT"));
        assertEquals(SmsOrderFlowOutcome.TERMINAL, replay.outcome());
        assertEquals(afterFirst, snapshot(fixture));
        assertEquals(acquireBefore + 1, timerCount(
                "apistation.provider.call", "provider", "MOCK",
                "operation", "ACQUIRE_NUMBER", "outcome", "SUCCESS"));
        assertEquals(pullBefore + 1, timerCount(
                "apistation.provider.call", "provider", "MOCK",
                "operation", "PULL_MESSAGES", "outcome", "SUCCESS"));
        assertEquals(allocationBefore + 1, timerCount(
                "apistation.order.number.allocation", "provider", "MOCK", "outcome", "SUCCESS"));
        assertEquals(arrivalBefore + 1, timerCount(
                "apistation.order.message.arrival", "provider", "MOCK", "outcome", "SUCCESS"));
        assertEquals(completedBefore + 1, counterCount(
                "apistation.order.terminal", "status", "COMPLETED", "trigger", "MESSAGE"));
    }

    @Test
    void repeatedConcurrentExecutionCreatesOneAttemptNumberMessageAndDebit() throws Exception {
        Fixture fixture = fixture("concurrent");
        int concurrency = 8;
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SmsOrderFlowResult>> futures = new ArrayList<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int index = 0; index < concurrency; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return flowService.execute(fixture.orderNo());
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<SmsOrderFlowResult> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        }

        assertEquals("COMPLETED", status(fixture.orderNo()));
        assertEquals(1, count("sms_order_provider_attempt", "order_id", fixture.orderId()));
        assertEquals(1, count("sms_number", "order_id", fixture.orderId()));
        assertEquals(1, count("sms_message", "order_id", fixture.orderId()));
        assertEquals(1, transactionCount(fixture.orderNo(), "DEBIT"));
        assertEquals(6, history(fixture.orderNo()).size());
    }

    @Test
    void noStockFailsAndRestoresAllFrozenFunds() {
        Fixture fixture = fixture("no_stock");
        scenarios.set(MockSmsProviderScenario.NO_STOCK);

        SmsOrderFlowResult result = flowService.execute(fixture.orderNo());

        assertEquals(SmsOrderFlowOutcome.FAILED, result.outcome());
        assertEquals("FAILED", status(fixture.orderNo()));
        assertEquals("PROVIDER_NO_STOCK", text(
                "select failure_code from sms_order where id = ?", fixture.orderId()));
        assertEquals(0, count("sms_number", "order_id", fixture.orderId()));
        assertEquals(new BigDecimal("10.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(fixture.accountId()));
        assertEquals(1, transactionCount(fixture.orderNo(), "FREEZE"));
        assertEquals(1, transactionCount(fixture.orderNo(), "UNFREEZE"));
        assertEquals(0, transactionCount(fixture.orderNo(), "DEBIT"));
    }

    @Test
    void temporaryAcquireFailureIsRecoverableWithoutDuplicateFreezeOrAttempt() {
        Fixture fixture = fixture("temporary");
        scenarios.set(MockSmsProviderScenario.TEMPORARILY_UNAVAILABLE);

        SmsOrderFlowResult pending = flowService.execute(fixture.orderNo());
        assertEquals(SmsOrderFlowOutcome.RETRY_PENDING, pending.outcome());
        assertEquals("ALLOCATING", status(fixture.orderNo()));
        assertEquals(new BigDecimal("7.0000"), available(fixture.accountId()));
        assertEquals(new BigDecimal("3.0000"), frozen(fixture.accountId()));

        scenarios.set(MockSmsProviderScenario.SUCCESS);
        assertEquals(SmsOrderFlowOutcome.COMPLETED, flowService.execute(fixture.orderNo()).outcome());
        assertEquals(1, count("sms_order_provider_attempt", "order_id", fixture.orderId()));
        assertEquals(1, transactionCount(fixture.orderNo(), "FREEZE"));
        assertEquals(1, transactionCount(fixture.orderNo(), "DEBIT"));
    }

    @Test
    void queryAndMessageTimeoutsRemainRecoverableUntilSuccess() {
        Fixture queryFixture = fixture("query_timeout");
        scenarios.set(MockSmsProviderScenario.QUERY_TIMEOUT);
        assertEquals(SmsOrderFlowOutcome.RETRY_PENDING,
                flowService.execute(queryFixture.orderNo()).outcome());
        assertEquals("WAITING_MESSAGE", status(queryFixture.orderNo()));
        assertEquals(1, count("sms_number", "order_id", queryFixture.orderId()));
        assertEquals(new BigDecimal("3.0000"), frozen(queryFixture.accountId()));

        scenarios.set(MockSmsProviderScenario.SUCCESS);
        assertEquals(SmsOrderFlowOutcome.COMPLETED,
                flowService.execute(queryFixture.orderNo()).outcome());

        Fixture messageFixture = fixture("message_timeout");
        scenarios.set(MockSmsProviderScenario.MESSAGE_TIMEOUT);
        assertEquals(SmsOrderFlowOutcome.RETRY_PENDING,
                flowService.execute(messageFixture.orderNo()).outcome());
        assertEquals("WAITING_MESSAGE", status(messageFixture.orderNo()));
        scenarios.set(MockSmsProviderScenario.SUCCESS);
        assertEquals(SmsOrderFlowOutcome.COMPLETED,
                flowService.execute(messageFixture.orderNo()).outcome());
    }

    @Test
    void unknownAcquireOutcomeReconcilesThroughStableProviderIdempotency() {
        Fixture fixture = fixture("unknown");
        scenarios.set(MockSmsProviderScenario.ACQUIRE_OUTCOME_UNKNOWN);

        assertEquals(SmsOrderFlowOutcome.RETRY_PENDING,
                flowService.execute(fixture.orderNo()).outcome());
        assertEquals("ALLOCATING", status(fixture.orderNo()));
        assertEquals("TIMEOUT", text(
                "select status from sms_order_provider_attempt where order_id = ?", fixture.orderId()));

        assertEquals(SmsOrderFlowOutcome.COMPLETED,
                flowService.execute(fixture.orderNo()).outcome());
        assertEquals(1, count("sms_order_provider_attempt", "order_id", fixture.orderId()));
        assertEquals(1, count("sms_number", "order_id", fixture.orderId()));
        assertEquals(1, count("sms_message", "order_id", fixture.orderId()));
        assertEquals(1, transactionCount(fixture.orderNo(), "DEBIT"));
    }

    @Test
    void waitingOrderCanCancelOrExpireAndAlwaysUnfreezesExactlyOnce() {
        Fixture cancelled = fixture("cancel_waiting");
        scenarios.set(MockSmsProviderScenario.MESSAGE_TIMEOUT);
        flowService.execute(cancelled.orderNo());
        long version = jdbcTemplate.queryForObject(
                "select version from sms_order where id = ?", Long.class, cancelled.orderId());
        cancellationService.cancel(new CancelOrderCommand(
                cancelled.userId(), cancelled.orderNo(), version, "用户停止等待", "flow-cancel"));
        assertEquals("CANCELLED", status(cancelled.orderNo()));
        assertEquals(new BigDecimal("10.0000"), available(cancelled.accountId()));
        assertEquals(1, transactionCount(cancelled.orderNo(), "UNFREEZE"));
        assertEquals(1, releaseJob.runOnce(20).released());
        assertEquals("RELEASED", text(
                "select status from sms_number where order_id = ?", cancelled.orderId()));
        assertEquals(0, releaseJob.runOnce(20).scanned());

        Fixture expired = fixture("expire_waiting");
        flowService.execute(expired.orderNo());
        LocalDateTime createdAt = jdbcTemplate.queryForObject(
                "select created_at from sms_order where id = ?", LocalDateTime.class, expired.orderId());
        jdbcTemplate.update(
                "update sms_order set expires_at = ? where id = ?",
                createdAt.plusNanos(1_000_000), expired.orderId());
        assertEquals(1, timeoutJob.runOnce(20, 20).expired());
        assertEquals("EXPIRED", status(expired.orderNo()));
        assertEquals(new BigDecimal("10.0000"), available(expired.accountId()));
        assertEquals(new BigDecimal("0.0000"), frozen(expired.accountId()));
        assertEquals(1, releaseJob.runOnce(20).released());
        assertEquals("RELEASED", text(
                "select status from sms_number where order_id = ?", expired.orderId()));
        assertEquals(1, transactionCount(expired.orderNo(), "UNFREEZE"));
        assertEquals(0, transactionCount(expired.orderNo(), "DEBIT"));
    }

    @Test
    void pendingReleaseRepositoryReturnsControlledFactsAndRedactsExternalReference() {
        Fixture fixture = fixture("release_reconciliation");
        scenarios.set(MockSmsProviderScenario.MESSAGE_TIMEOUT);
        flowService.execute(fixture.orderNo());
        long version = jdbcTemplate.queryForObject(
                "select version from sms_order where id = ?", Long.class, fixture.orderId());
        cancellationService.cancel(new CancelOrderCommand(
                fixture.userId(), fixture.orderNo(), version, "停止等待", "release-reconcile"));
        jdbcTemplate.update(
                "update sms_number set status = 'RELEASE_OUTCOME_UNKNOWN' where order_id = ?",
                fixture.orderId());

        var facts = reconciliationRepository.findPending("MOCK", 20);

        assertEquals(1, facts.size());
        assertEquals("RELEASE_OUTCOME_UNKNOWN", facts.getFirst().status());
        assertEquals(new BigDecimal("0.0000"), facts.getFirst().cost());
        assertEquals("CNY", facts.getFirst().currency());
        assertFalse(facts.getFirst().toString().contains(facts.getFirst().externalAllocationId()));
    }

    private Fixture fixture(String label) {
        String suffix = UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        jdbcTemplate.update("""
                insert into sys_user (
                    username, password_hash, nickname, user_type, status, real_name_status,
                    login_failed_count, version, deleted, created_at, updated_at)
                values (?, '{noop}unused', ?, 'NORMAL', 'ACTIVE', 'UNVERIFIED',
                    0, 0, false, current_timestamp, current_timestamp)
                """, "flow_" + suffix.substring(0, 12), label);
        Long userId = jdbcTemplate.queryForObject(
                "select id from sys_user where username = ?", Long.class,
                "flow_" + suffix.substring(0, 12));
        String countryCode = "F" + suffix.substring(0, 7);
        String serviceCode = "FLOW_" + suffix.substring(0, 12);
        jdbcTemplate.update("""
                insert into product_country (
                    country_code, name_cn, sort_no, status, version, deleted, created_at, updated_at)
                values (?, '流程测试国家', 0, 'ACTIVE', 0, false, current_timestamp, current_timestamp)
                """, countryCode);
        Long countryId = jdbcTemplate.queryForObject(
                "select id from product_country where country_code = ?", Long.class, countryCode);
        jdbcTemplate.update("""
                insert into product_service (
                    service_code, service_name, platform_name, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, '流程测试服务', 'Mock', 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, serviceCode);
        Long serviceId = jdbcTemplate.queryForObject(
                "select id from product_service where service_code = ?", Long.class, serviceCode);
        String skuCode = "SKU_" + suffix.substring(0, 12);
        jdbcTemplate.update("""
                insert into product_sku (
                    sku_code, country_id, service_id, operator_code, sale_price, currency,
                    validity_seconds, daily_limit_per_user, sort_no, status, version, deleted,
                    created_at, updated_at)
                values (?, ?, ?, 'ANY', 3.0000, 'CNY', 1200, null, 0, 'ACTIVE', 0, false,
                    current_timestamp, current_timestamp)
                """, skuCode, countryId, serviceId);
        Long skuId = jdbcTemplate.queryForObject(
                "select id from product_sku where sku_code = ?", Long.class, skuCode);
        jdbcTemplate.update("""
                insert into wallet_account (
                    user_id, currency, available_balance, frozen_balance, status, version,
                    created_at, updated_at)
                values (?, 'CNY', 10.0000, 0.0000, 'ACTIVE', 0,
                    current_timestamp, current_timestamp)
                """, userId);
        Long accountId = jdbcTemplate.queryForObject(
                "select id from wallet_account where user_id = ?", Long.class, userId);
        CreateOrderResult created = orderCreationService.create(new CreateOrderCommand(
                userId, skuId, "FLOW-" + suffix, "127.0.0.1", "flow-test"));
        return new Fixture(
                userId, accountId, created.order().id(), created.order().orderNo());
    }

    private Snapshot snapshot(Fixture fixture) {
        return new Snapshot(
                status(fixture.orderNo()),
                count("sms_order_status_log", "order_id", fixture.orderId()),
                count("sms_order_provider_attempt", "order_id", fixture.orderId()),
                count("sms_number", "order_id", fixture.orderId()),
                count("sms_message", "order_id", fixture.orderId()),
                transactionCount(fixture.orderNo(), "FREEZE"),
                transactionCount(fixture.orderNo(), "DEBIT"),
                transactionCount(fixture.orderNo(), "UNFREEZE"),
                available(fixture.accountId()),
                frozen(fixture.accountId()));
    }

    private List<String> history(String orderNo) {
        return jdbcTemplate.queryForList(
                "select to_status from sms_order_status_log where order_no = ? order by id",
                String.class,
                orderNo);
    }

    private String status(String orderNo) {
        return text("select status from sms_order where order_no = ?", orderNo);
    }

    private int count(String table, String column, Object value) {
        return jdbcTemplate.queryForObject(
                "select count(*) from " + table + " where " + column + " = ?",
                Integer.class,
                value);
    }

    private int transactionCount(String orderNo, String type) {
        return jdbcTemplate.queryForObject(
                "select count(*) from wallet_transaction where biz_no = ? and biz_type = ?",
                Integer.class,
                orderNo,
                type);
    }

    private BigDecimal available(Long accountId) {
        return jdbcTemplate.queryForObject(
                "select available_balance from wallet_account where id = ?", BigDecimal.class, accountId);
    }

    private BigDecimal frozen(Long accountId) {
        return jdbcTemplate.queryForObject(
                "select frozen_balance from wallet_account where id = ?", BigDecimal.class, accountId);
    }

    private String text(String sql, Object argument) {
        return jdbcTemplate.queryForObject(sql, String.class, argument);
    }

    private double timerCount(String name, String... tags) {
        Timer timer = meterRegistry.find(name).tags(tags).timer();
        return timer == null ? 0 : timer.count();
    }

    private double counterCount(String name, String... tags) {
        Counter counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }

    private static String decrypt(String protectedValue) throws Exception {
        byte[] payload = Base64.getDecoder().decode(protectedValue.substring(3));
        byte[] iv = java.util.Arrays.copyOfRange(payload, 0, 12);
        byte[] ciphertext = java.util.Arrays.copyOfRange(payload, 12, payload.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(TEST_KEY, "AES"), new GCMParameterSpec(128, iv));
        if (protectedValue.startsWith("v2:")) {
            cipher.updateAAD("apistation:message:v2:v1"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return new String(cipher.doFinal(ciphertext), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private record Fixture(Long userId, Long accountId, Long orderId, String orderNo) {
    }

    private record Snapshot(
            String status,
            int histories,
            int attempts,
            int numbers,
            int messages,
            int freezes,
            int debits,
            int unfreezes,
            BigDecimal available,
            BigDecimal frozen) {
    }

    static final class ScenarioControl {
        private final AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.SUCCESS);

        void set(MockSmsProviderScenario value) {
            scenario.set(value);
        }

        MockSmsProviderScenario get() {
            return scenario.get();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ControlledMockConfiguration {

        @Bean
        ScenarioControl scenarioControl() {
            return new ScenarioControl();
        }

        @Bean
        @Primary
        SmsProvider transactionCheckingMock(
                MockSmsProviderProperties properties,
                ScenarioControl scenarios) {
            MockSmsProvider delegate = new MockSmsProvider(
                    Clock.systemUTC(), properties, scenarios::get);
            return new TransactionCheckingSmsProvider(delegate);
        }
    }

    private record TransactionCheckingSmsProvider(SmsProvider delegate) implements SmsProvider {

        @Override
        public String providerCode() {
            return delegate.providerCode();
        }

        @Override
        public SmsProviderCapabilities capabilities() {
            return delegate.capabilities();
        }

        @Override
        public SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request)
                throws SmsProviderException {
            requireNoTransaction();
            return delegate.acquireNumber(request);
        }

        @Override
        public SmsAllocationSnapshot queryAllocation(SmsAllocationQuery query)
                throws SmsProviderException {
            requireNoTransaction();
            return delegate.queryAllocation(query);
        }

        @Override
        public SmsCancellationResult cancelAllocation(SmsCancellationRequest request)
                throws SmsProviderException {
            requireNoTransaction();
            return delegate.cancelAllocation(request);
        }

        @Override
        public SmsMessageBatch pullMessages(SmsMessageQuery query) throws SmsProviderException {
            requireNoTransaction();
            return delegate.pullMessages(query);
        }

        private static void requireNoTransaction() {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new AssertionError("provider I/O must execute outside database transactions");
            }
        }
    }
}
