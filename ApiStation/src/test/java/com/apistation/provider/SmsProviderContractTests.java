package com.apistation.provider;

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
import com.apistation.provider.api.SmsProviderRetryDisposition;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmsProviderContractTests {

    private static final Instant NOW = Instant.parse("2026-08-01T08:00:00Z");
    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(20));

    @Test
    void acquisitionRequestUsesOnlyNormalizedLocalSemantics() {
        SmsNumberAcquisitionRequest request = acquisitionRequest();

        assertEquals("REQ-001", request.requestId());
        assertEquals("CN", request.countryCode());
        assertEquals("TELEGRAM", request.serviceCode());
        assertEquals("CMCC", request.operatorCode());
        assertFalse(request.toString().contains("idem-private-value"));

        assertThrows(IllegalArgumentException.class, () -> new SmsNumberAcquisitionRequest(
                "REQ-002", "ORD-002", 0, "SERVICE-1", new BigDecimal("1.0000"), "CNY",
                "CN", "TELEGRAM", null, "IDEM-002", EXPIRES_AT));
        assertThrows(IllegalArgumentException.class, () -> new SmsNumberAcquisitionRequest(
                "REQ-003", "ORD-003", 1, "SERVICE-1", new BigDecimal("1.0000"), "CNY",
                "C N", "TELEGRAM", null, "IDEM-003", EXPIRES_AT));
    }

    @Test
    void sensitiveNumberAndMessageContentAreRedactedAndBatchIsImmutable() {
        SmsNumberAllocation allocation = allocation();
        SmsProviderMessage message = message();
        List<SmsProviderMessage> source = new ArrayList<>();
        source.add(message);
        SmsMessageBatch batch = new SmsMessageBatch(" mock ", "ALLOC-001", source, NOW, false);
        source.clear();

        assertEquals(new BigDecimal("1.2300"), allocation.cost());
        assertEquals("CNY", allocation.currency());
        assertFalse(allocation.toString().contains("+8613800138000"));
        assertFalse(message.toString().contains("验证码 123456"));
        assertEquals(1, batch.messages().size());
        assertThrows(UnsupportedOperationException.class, () -> batch.messages().clear());
        assertThrows(IllegalArgumentException.class, () -> new SmsMessageBatch(
                "OTHER", "ALLOC-001", List.of(message), NOW, false));
    }

    @Test
    void stableFailureTypesDefineSafeRetryDisposition() {
        assertEquals(SmsProviderRetryDisposition.TRY_ANOTHER_PROVIDER,
                SmsProviderFailureType.NO_STOCK.retryDisposition());
        assertTrue(SmsProviderFailureType.NO_STOCK.retryable());
        assertEquals(SmsProviderRetryDisposition.RETRY_SAME_PROVIDER,
                SmsProviderFailureType.TIMEOUT.retryDisposition());
        assertTrue(SmsProviderFailureType.TIMEOUT.retryable());
        assertEquals(SmsProviderRetryDisposition.RECONCILE_FIRST,
                SmsProviderFailureType.OUTCOME_UNKNOWN.retryDisposition());
        assertFalse(SmsProviderFailureType.OUTCOME_UNKNOWN.retryable());
        assertEquals(SmsProviderRetryDisposition.DO_NOT_RETRY,
                SmsProviderFailureType.INVALID_REQUEST.retryDisposition());

        SmsProviderException exception = new SmsProviderException(
                " mock ", SmsProviderFailureType.RATE_LIMITED, Duration.ofSeconds(5));
        assertEquals("MOCK", exception.providerCode());
        assertEquals(SmsProviderFailureType.RATE_LIMITED, exception.failureType());
        assertEquals(Duration.ofSeconds(5), exception.retryAfter().orElseThrow());
        assertEquals("短信供应商调用失败: RATE_LIMITED", exception.getMessage());
        assertFalse(exception.getMessage().contains("token"));
        assertEquals(1, SmsProviderException.class.getConstructors().length);
        assertArrayEquals(
                new Class<?>[]{String.class, SmsProviderFailureType.class, Duration.class},
                SmsProviderException.class.getConstructors()[0].getParameterTypes());
        assertTrue(Arrays.stream(SmsProviderException.class.getConstructors())
                .flatMap(constructor -> Arrays.stream(constructor.getParameterTypes()))
                .noneMatch(Throwable.class::isAssignableFrom));
    }

    @Test
    void oneAdapterCanImplementAllOperationsWithoutVendorDtos() throws SmsProviderException {
        SmsProvider provider = new ContractOnlyProvider();

        SmsNumberAllocation allocated = provider.acquireNumber(acquisitionRequest());
        SmsAllocationSnapshot snapshot = provider.queryAllocation(
                new SmsAllocationQuery("REQ-QUERY", "ORD-001", allocated.externalAllocationId()));
        SmsMessageBatch messages = provider.pullMessages(
                new SmsMessageQuery("REQ-MESSAGE", "ORD-001", allocated.externalAllocationId(), null, 20));
        SmsCancellationResult cancellation = provider.cancelAllocation(
                new SmsCancellationRequest("REQ-CANCEL", "ORD-001", allocated.externalAllocationId()));

        assertEquals("MOCK", provider.providerCode());
        assertEquals(new SmsProviderCapabilities(true, true, true), provider.capabilities());
        assertEquals(SmsAllocationStatus.ACTIVE, snapshot.status());
        assertEquals("MSG-001", messages.messages().getFirst().externalMessageId());
        assertEquals(SmsCancellationStatus.CANCELLED, cancellation.status());
    }

    @Test
    void publicDataTypesCannotCarryOpenEndedVendorPayloads() {
        Set<Class<?>> records = Set.of(
                SmsProviderCapabilities.class,
                SmsNumberAcquisitionRequest.class,
                SmsNumberAllocation.class,
                SmsAllocationQuery.class,
                SmsAllocationSnapshot.class,
                SmsCancellationRequest.class,
                SmsCancellationResult.class,
                SmsMessageQuery.class,
                SmsProviderMessage.class,
                SmsMessageBatch.class
        );

        for (Class<?> record : records) {
            for (RecordComponent component : record.getRecordComponents()) {
                Class<?> type = component.getType();
                assertFalse(type == Object.class || Map.class.isAssignableFrom(type) || type.isArray(),
                        () -> record.getSimpleName() + "." + component.getName() + " 不能承载上游原始负载");
                assertFalse(type.getName().startsWith("com.apistation.provider.internal"));
            }
        }

        for (var method : SmsProvider.class.getDeclaredMethods()) {
            assertFalse(method.getReturnType() == Object.class || Map.class.isAssignableFrom(method.getReturnType()));
            for (Class<?> parameterType : method.getParameterTypes()) {
                assertTrue(parameterType.getName().startsWith("com.apistation.provider.api"),
                        () -> method.getName() + " 只能接收 provider.api 的稳定请求类型");
            }
        }
    }

    private SmsNumberAcquisitionRequest acquisitionRequest() {
        return new SmsNumberAcquisitionRequest(
                " REQ-001 ",
                " ORD-001 ",
                1001,
                " SERVICE-1001 ",
                new BigDecimal("1.2300"),
                " cny ",
                " cn ",
                " telegram ",
                " cmcc ",
                "idem-private-value",
                EXPIRES_AT
        );
    }

    private SmsNumberAllocation allocation() {
        return new SmsNumberAllocation(
                " mock ",
                " ALLOC-001 ",
                "+8613800138000",
                " cn ",
                new BigDecimal("1.2300"),
                " cny ",
                NOW,
                EXPIRES_AT
        );
    }

    private SmsProviderMessage message() {
        return new SmsProviderMessage(
                "MOCK", "ALLOC-001", "MSG-001", "验证码 123456", NOW.plusSeconds(30));
    }

    private final class ContractOnlyProvider implements SmsProvider {

        @Override
        public String providerCode() {
            return "MOCK";
        }

        @Override
        public SmsProviderCapabilities capabilities() {
            return new SmsProviderCapabilities(true, true, true);
        }

        @Override
        public SmsNumberAllocation acquireNumber(SmsNumberAcquisitionRequest request) {
            return allocation();
        }

        @Override
        public SmsAllocationSnapshot queryAllocation(SmsAllocationQuery query) {
            return new SmsAllocationSnapshot(
                    providerCode(), query.externalAllocationId(), SmsAllocationStatus.ACTIVE, NOW, EXPIRES_AT);
        }

        @Override
        public SmsCancellationResult cancelAllocation(SmsCancellationRequest request) {
            return new SmsCancellationResult(
                    providerCode(), request.externalAllocationId(), SmsCancellationStatus.CANCELLED, NOW);
        }

        @Override
        public SmsMessageBatch pullMessages(SmsMessageQuery query) {
            return new SmsMessageBatch(providerCode(), query.externalAllocationId(), List.of(message()), NOW, false);
        }
    }
}
