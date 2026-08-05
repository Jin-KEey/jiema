package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsAllocationSnapshot;
import com.apistation.provider.api.SmsAllocationStatus;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationResult;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderCapabilities;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsProviderMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 仅用于开发和测试环境的内存短信供应商。
 *
 * <p>实现测试号码、延迟短信以及类型安全的可控故障场景，不访问数据库或外部网络。</p>
 */
@Component
@Profile({"dev", "test"})
@EnableConfigurationProperties(MockSmsProviderProperties.class)
public final class MockSmsProvider implements SmsProvider {

    static final String PROVIDER_CODE = "MOCK";
    static final String TEST_NUMBER_PREFIX = "000000";
    static final Duration ALLOCATION_TTL = Duration.ofMinutes(20);
    static final BigDecimal COST = new BigDecimal("0.0000");
    static final String CURRENCY = "CNY";

    private static final SmsProviderCapabilities CAPABILITIES =
            new SmsProviderCapabilities(true, true, true);

    private final Clock clock;
    private final MockSmsProviderProperties properties;
    private final Supplier<MockSmsProviderScenario> scenarioSupplier;
    private final AtomicLong allocationSequence = new AtomicLong();
    private final ConcurrentMap<String, StoredAllocation> allocationsByIdempotencyKey =
            new ConcurrentHashMap<>();
    private final ConcurrentMap<String, StoredAllocation> allocationsByExternalId =
            new ConcurrentHashMap<>();

    @Autowired
    public MockSmsProvider(MockSmsProviderProperties properties) {
        this(Clock.systemUTC(), properties, properties::scenario);
    }

    MockSmsProvider(Clock clock) {
        this(clock, new MockSmsProviderProperties(null, null, null, null, null));
    }

    MockSmsProvider(Clock clock, MockSmsProviderProperties properties) {
        this(clock, properties, properties::scenario);
    }

    MockSmsProvider(
            Clock clock,
            MockSmsProviderProperties properties,
            Supplier<MockSmsProviderScenario> scenarioSupplier
    ) {
        this.clock = Objects.requireNonNull(clock, "clock 不能为空");
        this.properties = Objects.requireNonNull(properties, "properties 不能为空");
        this.scenarioSupplier = Objects.requireNonNull(scenarioSupplier, "scenarioSupplier 不能为空");
    }

    @Override
    public String providerCode() {
        return PROVIDER_CODE;
    }

    @Override
    public SmsProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request) throws SmsProviderException {
        Objects.requireNonNull(request, "request 不能为空");
        AllocationFingerprint requestedFingerprint = AllocationFingerprint.from(request);
        StoredAllocation known = allocationsByIdempotencyKey.get(request.idempotencyKey());
        if (known != null) {
            if (!known.fingerprint().equals(requestedFingerprint)) {
                throw failure(SmsProviderFailureType.CONFLICT, null);
            }
            return replayAcquisition(known);
        }

        MockSmsProviderScenario scenario = scenario();
        switch (scenario) {
            case NO_STOCK -> throw failure(SmsProviderFailureType.NO_STOCK, null);
            case TEMPORARILY_UNAVAILABLE -> throw failure(
                    SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, properties.retryAfter());
            case UNKNOWN_ERROR -> throw failure(SmsProviderFailureType.UNKNOWN, null);
            default -> {
                // 其他场景不在号码创建前失败。
            }
        }

        AtomicReference<StoredAllocation> selected = new AtomicReference<>();
        AtomicBoolean conflict = new AtomicBoolean();

        allocationsByIdempotencyKey.compute(request.idempotencyKey(), (key, existing) -> {
            if (existing == null) {
                StoredAllocation created = createAllocation(
                        request,
                        requestedFingerprint,
                        scenario == MockSmsProviderScenario.ACQUIRE_OUTCOME_UNKNOWN
                );
                allocationsByExternalId.put(created.allocation().externalAllocationId(), created);
                selected.set(created);
                return created;
            }
            if (!existing.fingerprint().equals(requestedFingerprint)) {
                conflict.set(true);
            }
            selected.set(existing);
            return existing;
        });

        if (conflict.get()) {
            throw failure(SmsProviderFailureType.CONFLICT, null);
        }
        return replayAcquisition(selected.get());
    }

    @Override
    public SmsAllocationSnapshot queryAllocation(SmsAllocationQuery query) throws SmsProviderException {
        Objects.requireNonNull(query, "query 不能为空");
        StoredAllocation stored = findOwnedAllocation(query.externalAllocationId(), query.orderNo());
        failReadOperation(MockSmsProviderScenario.QUERY_TIMEOUT);
        return stored.snapshot(clock.instant());
    }

    @Override
    public SmsCancellationResult cancelAllocation(SmsCancellationRequest request) throws SmsProviderException {
        Objects.requireNonNull(request, "request 不能为空");
        StoredAllocation stored = findOwnedAllocation(request.externalAllocationId(), request.orderNo());
        MockSmsProviderScenario scenario = scenario();
        if (scenario == MockSmsProviderScenario.TEMPORARILY_UNAVAILABLE) {
            throw failure(SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, properties.retryAfter());
        }
        if (scenario == MockSmsProviderScenario.UNKNOWN_ERROR) {
            throw failure(SmsProviderFailureType.UNKNOWN, null);
        }
        SmsCancellationResult result = stored.cancel(clock.instant());
        if (scenario == MockSmsProviderScenario.CANCEL_OUTCOME_UNKNOWN
                && result.status() == SmsCancellationStatus.CANCELLED) {
            throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN, null);
        }
        return result;
    }

    @Override
    public SmsMessageBatch pullMessages(SmsMessageQuery query) throws SmsProviderException {
        Objects.requireNonNull(query, "query 不能为空");
        StoredAllocation stored = findOwnedAllocation(query.externalAllocationId(), query.orderNo());
        failReadOperation(MockSmsProviderScenario.MESSAGE_TIMEOUT);
        return stored.pullMessages(query, clock.instant());
    }

    private StoredAllocation createAllocation(
            SmsNumberAcquisitionRequest request,
            AllocationFingerprint fingerprint,
            boolean acquireOutcomeUnknown
    ) {
        long sequence = allocationSequence.incrementAndGet();
        Instant allocatedAt = clock.instant();
        String externalAllocationId = "MOCK-ALLOC-" + sequence;
        String phoneNumber = TEST_NUMBER_PREFIX + String.format(Locale.ROOT, "%010d", sequence);
        SmsNumberAllocation allocation = new SmsNumberAllocation(
                PROVIDER_CODE,
                externalAllocationId,
                phoneNumber,
                request.countryCode(),
                COST,
                CURRENCY,
                allocatedAt,
                allocatedAt.plus(ALLOCATION_TTL)
        );
        return new StoredAllocation(
                request.orderNo(),
                fingerprint,
                allocation,
                allocatedAt.plus(properties.messageDelay()),
                properties.renderMessage(),
                acquireOutcomeUnknown
        );
    }

    private SmsNumberAllocation replayAcquisition(StoredAllocation stored) throws SmsProviderException {
        if (stored.consumeAcquireOutcomeUnknown()) {
            throw failure(SmsProviderFailureType.OUTCOME_UNKNOWN, null);
        }
        return stored.allocation();
    }

    private StoredAllocation findOwnedAllocation(String externalAllocationId, String orderNo)
            throws SmsProviderException {
        StoredAllocation stored = allocationsByExternalId.get(externalAllocationId);
        if (stored == null || !stored.orderNo().equals(orderNo)) {
            throw failure(SmsProviderFailureType.ALLOCATION_NOT_FOUND, null);
        }
        return stored;
    }

    private void failReadOperation(MockSmsProviderScenario timeoutScenario) throws SmsProviderException {
        MockSmsProviderScenario scenario = scenario();
        if (scenario == timeoutScenario) {
            throw failure(SmsProviderFailureType.TIMEOUT, properties.retryAfter());
        }
        if (scenario == MockSmsProviderScenario.TEMPORARILY_UNAVAILABLE) {
            throw failure(SmsProviderFailureType.TEMPORARILY_UNAVAILABLE, properties.retryAfter());
        }
        if (scenario == MockSmsProviderScenario.UNKNOWN_ERROR) {
            throw failure(SmsProviderFailureType.UNKNOWN, null);
        }
    }

    private MockSmsProviderScenario scenario() {
        return Objects.requireNonNull(scenarioSupplier.get(), "Mock 供应商场景不能为空");
    }

    private SmsProviderException failure(SmsProviderFailureType failureType, Duration retryAfter) {
        return new SmsProviderException(PROVIDER_CODE, failureType, retryAfter);
    }

    private record AllocationFingerprint(
            String orderNo,
            long productSkuId,
            String externalProductCode,
            BigDecimal quotedCost,
            String currency,
            String countryCode,
            String serviceCode,
            String operatorCode
    ) {

        private static AllocationFingerprint from(SmsNumberAcquisitionRequest request) {
            return new AllocationFingerprint(
                    request.orderNo(),
                    request.productSkuId(),
                    request.externalProductCode(),
                    request.quotedCost(),
                    request.currency(),
                    request.countryCode(),
                    request.serviceCode(),
                    request.operatorCode()
            );
        }
    }

    private static final class StoredAllocation {

        private final String orderNo;
        private final AllocationFingerprint fingerprint;
        private final SmsNumberAllocation allocation;
        private final Instant messageAvailableAt;
        private final String messageContent;
        private volatile SmsAllocationStatus status = SmsAllocationStatus.ACTIVE;
        private Instant terminalAt;
        private SmsProviderMessage message;
        private final AtomicBoolean acquireOutcomeUnknownPending;

        private StoredAllocation(
                String orderNo,
                AllocationFingerprint fingerprint,
                SmsNumberAllocation allocation,
                Instant messageAvailableAt,
                String messageContent,
                boolean acquireOutcomeUnknown
        ) {
            this.orderNo = orderNo;
            this.fingerprint = fingerprint;
            this.allocation = allocation;
            this.messageAvailableAt = messageAvailableAt;
            this.messageContent = messageContent;
            this.acquireOutcomeUnknownPending = new AtomicBoolean(acquireOutcomeUnknown);
        }

        private String orderNo() {
            return orderNo;
        }

        private AllocationFingerprint fingerprint() {
            return fingerprint;
        }

        private SmsNumberAllocation allocation() {
            return allocation;
        }

        private boolean consumeAcquireOutcomeUnknown() {
            return acquireOutcomeUnknownPending.compareAndSet(true, false);
        }

        private synchronized SmsAllocationSnapshot snapshot(Instant observedAt) {
            completeIfMessageAvailable(observedAt);
            return new SmsAllocationSnapshot(
                    PROVIDER_CODE,
                    allocation.externalAllocationId(),
                    status,
                    observedAt,
                    allocation.expiresAt()
            );
        }

        private synchronized SmsCancellationResult cancel(Instant observedAt) {
            completeIfMessageAvailable(observedAt);
            if (status == SmsAllocationStatus.ACTIVE) {
                terminalAt = observedAt;
                status = SmsAllocationStatus.CANCELLED;
                return cancellationResult(SmsCancellationStatus.CANCELLED, observedAt);
            }
            Instant stableObservedAt = terminalAt == null ? observedAt : terminalAt;
            return cancellationResult(SmsCancellationStatus.ALREADY_CLOSED, stableObservedAt);
        }

        private synchronized SmsMessageBatch pullMessages(SmsMessageQuery query, Instant pulledAt) {
            completeIfMessageAvailable(pulledAt);
            List<SmsProviderMessage> messages = List.of();
            if (status == SmsAllocationStatus.COMPLETED) {
                if (message == null) {
                    message = new SmsProviderMessage(
                            PROVIDER_CODE,
                            allocation.externalAllocationId(),
                            "MOCK-MSG-" + allocation.externalAllocationId(),
                            messageContent,
                            messageAvailableAt
                    );
                }
                if (query.receivedAfter() == null || message.receivedAt().isAfter(query.receivedAfter())) {
                    messages = List.of(message);
                }
            }
            return new SmsMessageBatch(
                    PROVIDER_CODE,
                    allocation.externalAllocationId(),
                    messages,
                    pulledAt,
                    false
            );
        }

        private void completeIfMessageAvailable(Instant observedAt) {
            if (status == SmsAllocationStatus.ACTIVE && !observedAt.isBefore(messageAvailableAt)) {
                terminalAt = messageAvailableAt;
                status = SmsAllocationStatus.COMPLETED;
            }
        }

        private SmsCancellationResult cancellationResult(
                SmsCancellationStatus cancellationStatus,
                Instant observedAt
        ) {
            return new SmsCancellationResult(
                    PROVIDER_CODE,
                    allocation.externalAllocationId(),
                    cancellationStatus,
                    observedAt
            );
        }
    }
}
