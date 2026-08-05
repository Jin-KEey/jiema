package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsAllocationStatus;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsProviderRetryDisposition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.env.MockEnvironment;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockSmsProviderTests {

    private static final Instant NOW = Instant.parse("2026-08-01T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void allocatesNonRoutableTestNumberWithStableCostAndExpiry() throws SmsProviderException {
        MockSmsProvider provider = new MockSmsProvider(CLOCK);

        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));

        assertEquals("MOCK", provider.providerCode());
        assertTrue(provider.capabilities().cancellationSupported());
        assertTrue(provider.capabilities().statusQuerySupported());
        assertTrue(provider.capabilities().messagePollingSupported());
        assertTrue(allocation.phoneNumber().matches("000000[0-9]{10}"));
        assertEquals(new BigDecimal("0.0000"), allocation.cost());
        assertEquals("CNY", allocation.currency());
        assertEquals(NOW, allocation.allocatedAt());
        assertEquals(NOW.plus(Duration.ofMinutes(20)), allocation.expiresAt());
        assertFalse(allocation.toString().contains(allocation.phoneNumber()));

        Profile profile = MockSmsProvider.class.getAnnotation(Profile.class);
        assertArrayEquals(new String[]{"dev", "test"}, profile.value());
    }

    @Test
    void replaysSameBusinessRequestButRejectsConflictingReuse() throws SmsProviderException {
        MockSmsProvider provider = new MockSmsProvider(CLOCK);
        SmsNumberAllocation first = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsNumberAllocation replay = provider.acquireNumber(request("REQ-2", "ORD-1", "IDEM-1", 1001));

        assertEquals(first, replay);

        SmsProviderException conflict = assertThrows(SmsProviderException.class,
                () -> provider.acquireNumber(request("REQ-3", "ORD-2", "IDEM-1", 1001)));
        assertEquals(SmsProviderFailureType.CONFLICT, conflict.failureType());
    }

    @Test
    void isolatesDifferentRequestsAndOrderOwnership() throws SmsProviderException {
        MockSmsProvider provider = new MockSmsProvider(CLOCK);
        SmsNumberAllocation first = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsNumberAllocation second = provider.acquireNumber(request("REQ-2", "ORD-2", "IDEM-2", 1001));

        assertNotEquals(first.externalAllocationId(), second.externalAllocationId());
        assertNotEquals(first.phoneNumber(), second.phoneNumber());
        assertEquals(SmsAllocationStatus.ACTIVE, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-1", "ORD-1", first.externalAllocationId())).status());

        SmsProviderException notFound = assertThrows(SmsProviderException.class,
                () -> provider.queryAllocation(
                        new SmsAllocationQuery("QUERY-2", "ORD-2", first.externalAllocationId())));
        assertEquals(SmsProviderFailureType.ALLOCATION_NOT_FOUND, notFound.failureType());
    }

    @Test
    void cancellationIsIdempotentAndVisibleToQueries() throws SmsProviderException {
        MockSmsProvider provider = new MockSmsProvider(CLOCK);
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsCancellationRequest cancellation =
                new SmsCancellationRequest("CANCEL-1", "ORD-1", allocation.externalAllocationId());

        assertEquals(SmsCancellationStatus.CANCELLED, provider.cancelAllocation(cancellation).status());
        assertEquals(SmsCancellationStatus.ALREADY_CLOSED, provider.cancelAllocation(cancellation).status());
        assertEquals(SmsAllocationStatus.CANCELLED, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-1", "ORD-1", allocation.externalAllocationId())).status());
    }

    @Test
    void concurrentSameKeyAllocatesExactlyOneNumber() throws Exception {
        MockSmsProvider provider = new MockSmsProvider(CLOCK);
        int concurrency = 24;
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SmsNumberAllocation>> futures = new ArrayList<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int index = 0; index < concurrency; index++) {
                int requestNumber = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return provider.acquireNumber(
                            request("REQ-" + requestNumber, "ORD-1", "IDEM-CONCURRENT", 1001));
                }));
            }
            ready.await();
            start.countDown();

            Set<String> externalIds = new java.util.HashSet<>();
            Set<String> phoneNumbers = new java.util.HashSet<>();
            for (Future<SmsNumberAllocation> future : futures) {
                SmsNumberAllocation allocation = future.get();
                externalIds.add(allocation.externalAllocationId());
                phoneNumbers.add(allocation.phoneNumber());
            }
            assertEquals(1, externalIds.size());
            assertEquals(1, phoneNumbers.size());
        }
    }

    @Test
    void returnsEmptyBeforeDelayAndStableRedactedMessageAtBoundary() throws SmsProviderException {
        MutableClock clock = new MutableClock(NOW);
        MockSmsProvider provider = new MockSmsProvider(clock, properties(Duration.ofSeconds(5)));
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsMessageQuery query = new SmsMessageQuery(
                "MESSAGE-1", "ORD-1", allocation.externalAllocationId(), null, 20);

        assertTrue(provider.pullMessages(query).messages().isEmpty());
        clock.advance(Duration.ofMillis(4999));
        assertTrue(provider.pullMessages(query).messages().isEmpty());
        assertEquals(SmsAllocationStatus.ACTIVE, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-1", "ORD-1", allocation.externalAllocationId())).status());

        clock.advance(Duration.ofMillis(1));
        SmsMessageBatch batch = provider.pullMessages(query);

        assertEquals(1, batch.messages().size());
        assertEquals("测试验证码：654321", batch.messages().getFirst().content());
        assertEquals(NOW.plusSeconds(5), batch.messages().getFirst().receivedAt());
        assertEquals(SmsAllocationStatus.COMPLETED, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-2", "ORD-1", allocation.externalAllocationId())).status());
        assertFalse(batch.messages().getFirst().toString().contains("654321"));
        assertFalse(batch.toString().contains("测试验证码：654321"));
    }

    @Test
    void concurrentPollingCreatesOneStableMessage() throws Exception {
        MutableClock clock = new MutableClock(NOW);
        MockSmsProvider provider = new MockSmsProvider(clock, properties(Duration.ofSeconds(5)));
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        clock.advance(Duration.ofSeconds(5));
        int concurrency = 24;
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SmsMessageBatch>> futures = new ArrayList<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int index = 0; index < concurrency; index++) {
                int requestNumber = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return provider.pullMessages(new SmsMessageQuery(
                            "MESSAGE-" + requestNumber,
                            "ORD-1",
                            allocation.externalAllocationId(),
                            null,
                            20
                    ));
                }));
            }
            ready.await();
            start.countDown();

            Set<String> messageIds = new java.util.HashSet<>();
            Set<String> contents = new java.util.HashSet<>();
            for (Future<SmsMessageBatch> future : futures) {
                SmsMessageBatch batch = future.get();
                assertEquals(1, batch.messages().size());
                messageIds.add(batch.messages().getFirst().externalMessageId());
                contents.add(batch.messages().getFirst().content());
            }
            assertEquals(1, messageIds.size());
            assertEquals(Set.of("测试验证码：654321"), contents);
        }
    }

    @Test
    void messagesAreIsolatedAndReceivedAfterCursorPreventsReplay() throws SmsProviderException {
        MutableClock clock = new MutableClock(NOW);
        MockSmsProvider provider = new MockSmsProvider(clock, properties(Duration.ofSeconds(5)));
        SmsNumberAllocation first = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsNumberAllocation second = provider.acquireNumber(request("REQ-2", "ORD-2", "IDEM-2", 1001));
        clock.advance(Duration.ofSeconds(5));

        var firstMessage = provider.pullMessages(new SmsMessageQuery(
                "MESSAGE-1", "ORD-1", first.externalAllocationId(), null, 20)).messages().getFirst();
        var secondMessage = provider.pullMessages(new SmsMessageQuery(
                "MESSAGE-2", "ORD-2", second.externalAllocationId(), null, 20)).messages().getFirst();

        assertNotEquals(firstMessage.externalMessageId(), secondMessage.externalMessageId());
        assertTrue(provider.pullMessages(new SmsMessageQuery(
                "MESSAGE-3",
                "ORD-1",
                first.externalAllocationId(),
                firstMessage.receivedAt(),
                20
        )).messages().isEmpty());
    }

    @Test
    void cancelledAllocationNeverGeneratesMessage() throws SmsProviderException {
        MutableClock clock = new MutableClock(NOW);
        MockSmsProvider provider = new MockSmsProvider(clock, properties(Duration.ofSeconds(5)));
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        provider.cancelAllocation(new SmsCancellationRequest(
                "CANCEL-1", "ORD-1", allocation.externalAllocationId()));
        clock.advance(Duration.ofSeconds(10));

        assertTrue(provider.pullMessages(new SmsMessageQuery(
                "MESSAGE-1", "ORD-1", allocation.externalAllocationId(), null, 20)).messages().isEmpty());
        assertEquals(SmsAllocationStatus.CANCELLED, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-1", "ORD-1", allocation.externalAllocationId())).status());
    }

    @Test
    void mockMessagePropertiesAreValidatedAndRedacted() {
        MockSmsProviderProperties defaults = new MockSmsProviderProperties(null, null, null, null, null);

        assertEquals(Duration.ofSeconds(2), defaults.messageDelay());
        assertEquals("您的验证码是 123456", defaults.renderMessage());
        assertFalse(defaults.toString().contains("123456"));
        assertFalse(defaults.toString().contains("您的验证码"));
        assertEquals(MockSmsProviderScenario.SUCCESS, defaults.scenario());
        assertEquals(Duration.ofSeconds(1), defaults.retryAfter());

        assertThrows(IllegalArgumentException.class, () -> new MockSmsProviderProperties(
                Duration.ofSeconds(-1), "验证码 {code}", "123456", null, null));
        assertThrows(IllegalArgumentException.class, () -> new MockSmsProviderProperties(
                Duration.ZERO, "没有占位符", "123456", null, null));
        assertThrows(IllegalArgumentException.class, () -> new MockSmsProviderProperties(
                Duration.ZERO, "验证码 {code}", "12AB", null, null));
        assertThrows(IllegalArgumentException.class, () -> new MockSmsProviderProperties(
                Duration.ZERO, "验证码 {code}", "123456", null, Duration.ZERO));
    }

    @Test
    void mockMessagePropertiesBindFromExternalConfiguration() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("apistation.provider.mock.message-delay", "7s")
                .withProperty("apistation.provider.mock.message-template", "外部配置验证码：{code}")
                .withProperty("apistation.provider.mock.verification-code", "778899")
                .withProperty("apistation.provider.mock.scenario", "query-timeout")
                .withProperty("apistation.provider.mock.retry-after", "4s");

        MockSmsProviderProperties properties = Binder.get(environment)
                .bind("apistation.provider.mock", Bindable.of(MockSmsProviderProperties.class))
                .orElseThrow(() -> new AssertionError("Mock 短信配置绑定失败"));

        assertEquals(Duration.ofSeconds(7), properties.messageDelay());
        assertEquals("外部配置验证码：778899", properties.renderMessage());
        assertEquals(MockSmsProviderScenario.QUERY_TIMEOUT, properties.scenario());
        assertEquals(Duration.ofSeconds(4), properties.retryAfter());
    }

    @Test
    void noStockIsRepeatableAndCreatesNoPartialAllocation() throws SmsProviderException {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.NO_STOCK);
        MockSmsProvider provider = provider(new MutableClock(NOW), scenario);

        for (int attempt = 0; attempt < 2; attempt++) {
            int requestNumber = attempt;
            SmsProviderException failure = assertThrows(SmsProviderException.class,
                    () -> provider.acquireNumber(request(
                            "REQ-" + requestNumber, "ORD-1", "IDEM-1", 1001)));
            assertEquals(SmsProviderFailureType.NO_STOCK, failure.failureType());
            assertEquals(SmsProviderRetryDisposition.TRY_ANOTHER_PROVIDER,
                    failure.failureType().retryDisposition());
            assertTrue(failure.retryAfter().isEmpty());
        }

        scenario.set(MockSmsProviderScenario.SUCCESS);
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-SUCCESS", "ORD-1", "IDEM-1", 1001));
        assertEquals("MOCK-ALLOC-1", allocation.externalAllocationId());
    }

    @Test
    void readTimeoutAndTemporaryFailureHaveRetryAfterWithoutMutation() throws SmsProviderException {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.SUCCESS);
        MutableClock clock = new MutableClock(NOW);
        MockSmsProvider provider = provider(clock, scenario);
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));

        scenario.set(MockSmsProviderScenario.QUERY_TIMEOUT);
        SmsProviderException queryTimeout = assertThrows(SmsProviderException.class,
                () -> provider.queryAllocation(
                        new SmsAllocationQuery("QUERY-1", "ORD-1", allocation.externalAllocationId())));
        assertEquals(SmsProviderFailureType.TIMEOUT, queryTimeout.failureType());
        assertEquals(SmsProviderRetryDisposition.RETRY_SAME_PROVIDER,
                queryTimeout.failureType().retryDisposition());
        assertEquals(Duration.ofSeconds(3), queryTimeout.retryAfter().orElseThrow());

        clock.advance(Duration.ofSeconds(5));
        scenario.set(MockSmsProviderScenario.MESSAGE_TIMEOUT);
        SmsProviderException messageTimeout = assertThrows(SmsProviderException.class,
                () -> provider.pullMessages(new SmsMessageQuery(
                        "MESSAGE-1", "ORD-1", allocation.externalAllocationId(), null, 20)));
        assertEquals(SmsProviderFailureType.TIMEOUT, messageTimeout.failureType());

        scenario.set(MockSmsProviderScenario.TEMPORARILY_UNAVAILABLE);
        SmsProviderException unavailable = assertThrows(SmsProviderException.class,
                () -> provider.queryAllocation(
                        new SmsAllocationQuery("QUERY-2", "ORD-1", allocation.externalAllocationId())));
        assertEquals(SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, unavailable.failureType());
        assertEquals(Duration.ofSeconds(3), unavailable.retryAfter().orElseThrow());

        scenario.set(MockSmsProviderScenario.SUCCESS);
        assertEquals(SmsAllocationStatus.COMPLETED, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-3", "ORD-1", allocation.externalAllocationId())).status());
        assertEquals(1, provider.pullMessages(new SmsMessageQuery(
                "MESSAGE-2", "ORD-1", allocation.externalAllocationId(), null, 20)).messages().size());
    }

    @Test
    void acquireOutcomeUnknownCreatesOneRecoverableIdempotentAllocation() throws SmsProviderException {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.ACQUIRE_OUTCOME_UNKNOWN);
        MockSmsProvider provider = provider(new MutableClock(NOW), scenario);
        SmsNumberAcquisitionRequest request = request("REQ-1", "ORD-1", "IDEM-1", 1001);

        SmsProviderException unknown = assertThrows(SmsProviderException.class,
                () -> provider.acquireNumber(request));
        assertEquals(SmsProviderFailureType.OUTCOME_UNKNOWN, unknown.failureType());
        assertEquals(SmsProviderRetryDisposition.RECONCILE_FIRST,
                unknown.failureType().retryDisposition());
        assertTrue(unknown.retryAfter().isEmpty());

        SmsNumberAllocation recovered = provider.acquireNumber(request("REQ-2", "ORD-1", "IDEM-1", 1001));
        assertEquals("MOCK-ALLOC-1", recovered.externalAllocationId());
        assertEquals(recovered, provider.acquireNumber(request("REQ-3", "ORD-1", "IDEM-1", 1001)));
    }

    @Test
    void cancelOutcomeUnknownAppliesOnceAndReplayRevealsTerminalState() throws SmsProviderException {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.SUCCESS);
        MockSmsProvider provider = provider(new MutableClock(NOW), scenario);
        SmsNumberAllocation allocation = provider.acquireNumber(request("REQ-1", "ORD-1", "IDEM-1", 1001));
        SmsCancellationRequest cancellation =
                new SmsCancellationRequest("CANCEL-1", "ORD-1", allocation.externalAllocationId());

        scenario.set(MockSmsProviderScenario.CANCEL_OUTCOME_UNKNOWN);
        SmsProviderException unknown = assertThrows(SmsProviderException.class,
                () -> provider.cancelAllocation(cancellation));
        assertEquals(SmsProviderFailureType.OUTCOME_UNKNOWN, unknown.failureType());
        assertEquals(SmsAllocationStatus.CANCELLED, provider.queryAllocation(
                new SmsAllocationQuery("QUERY-1", "ORD-1", allocation.externalAllocationId())).status());
        assertEquals(SmsCancellationStatus.ALREADY_CLOSED, provider.cancelAllocation(cancellation).status());
    }

    @Test
    void controlledUnknownErrorIsStableAndDoesNotExposeSensitiveValues() throws SmsProviderException {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.UNKNOWN_ERROR);
        MockSmsProvider provider = provider(new MutableClock(NOW), scenario);

        SmsProviderException unknown = assertThrows(SmsProviderException.class,
                () -> provider.acquireNumber(request("REQ-SECRET", "ORD-1", "IDEM-SECRET", 1001)));
        assertEquals(SmsProviderFailureType.UNKNOWN, unknown.failureType());
        assertFalse(unknown.getMessage().contains("IDEM-SECRET"));
        assertFalse(unknown.getMessage().contains("REQ-SECRET"));

        scenario.set(MockSmsProviderScenario.SUCCESS);
        assertEquals("MOCK-ALLOC-1", provider.acquireNumber(
                request("REQ-SUCCESS", "ORD-1", "IDEM-SECRET", 1001)).externalAllocationId());
    }

    @Test
    void concurrentNoStockFailuresAreStableAndLeaveNoAllocation() throws Exception {
        AtomicReference<MockSmsProviderScenario> scenario =
                new AtomicReference<>(MockSmsProviderScenario.NO_STOCK);
        MockSmsProvider provider = provider(new MutableClock(NOW), scenario);
        int concurrency = 24;
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<SmsProviderFailureType>> futures = new ArrayList<>();

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int index = 0; index < concurrency; index++) {
                int requestNumber = index;
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    try {
                        provider.acquireNumber(request(
                                "REQ-" + requestNumber, "ORD-1", "IDEM-CONCURRENT-FAIL", 1001));
                        throw new AssertionError("无库存场景不应成功");
                    } catch (SmsProviderException exception) {
                        return exception.failureType();
                    }
                }));
            }
            ready.await();
            start.countDown();
            for (Future<SmsProviderFailureType> future : futures) {
                assertEquals(SmsProviderFailureType.NO_STOCK, future.get());
            }
        }

        scenario.set(MockSmsProviderScenario.SUCCESS);
        assertEquals("MOCK-ALLOC-1", provider.acquireNumber(
                request("REQ-SUCCESS", "ORD-1", "IDEM-CONCURRENT-FAIL", 1001)).externalAllocationId());
    }

    private MockSmsProviderProperties properties(Duration delay) {
        return new MockSmsProviderProperties(
                delay,
                "测试验证码：{code}",
                "654321",
                MockSmsProviderScenario.SUCCESS,
                Duration.ofSeconds(3)
        );
    }

    private MockSmsProvider provider(
            MutableClock clock,
            AtomicReference<MockSmsProviderScenario> scenario
    ) {
        return new MockSmsProvider(clock, properties(Duration.ofSeconds(5)), scenario::get);
    }

    private SmsNumberAcquisitionRequest request(
            String requestId,
            String orderNo,
            String idempotencyKey,
            long productSkuId
    ) {
        return new SmsNumberAcquisitionRequest(
                requestId,
                orderNo,
                productSkuId,
                "MOCK-SERVICE-" + productSkuId,
                new BigDecimal("0.0000"),
                "CNY",
                "CN",
                "TELEGRAM",
                "CMCC",
                idempotencyKey,
                NOW.plusSeconds(30)
        );
    }

    private static final class MutableClock extends Clock {

        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        private MutableClock(Instant initial) {
            this(new AtomicReference<>(initial), ZoneOffset.UTC);
        }

        private MutableClock(AtomicReference<Instant> current, ZoneId zone) {
            this.current = current;
            this.zone = zone;
        }

        private void advance(Duration duration) {
            current.updateAndGet(instant -> instant.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(current, zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
