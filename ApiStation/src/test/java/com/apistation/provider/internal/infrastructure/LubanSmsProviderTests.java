package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsProductMode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LubanSmsProviderTests {

    private static final Instant NOW = Instant.parse("2026-08-04T10:00:00Z");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void declaresCancellationAndPollingWithoutIndependentStatusQuery() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        LubanSmsProvider provider = provider(client, Clock.fixed(NOW, ZoneOffset.UTC));

        assertEquals("LUBAN", provider.providerCode());
        assertTrue(provider.capabilities().cancellationSupported());
        assertFalse(provider.capabilities().statusQuerySupported());
        assertTrue(provider.capabilities().messagePollingSupported());

        SmsProviderException exception = assertThrows(SmsProviderException.class, () ->
                provider.queryAllocation(new SmsAllocationQuery("Q-1", "ORDER-1", "88")));
        assertEquals(SmsProviderFailureType.UNSUPPORTED_OPERATION, exception.failureType());
        verifyNoInteractions(client);
    }

    @Test
    void acquireMapsNumericAndStringRequestIdsUsingLockedSnapshot() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.getNumber("230698")).thenReturn(json("""
                {"code":0,"msg":"","number":"79781901206","request_id":230698}
                """));
        LubanSmsProvider provider = provider(client, Clock.fixed(NOW, ZoneOffset.UTC));

        SmsNumberAllocation numeric = provider.acquireNumber(request("CNY"));

        assertEquals("230698", numeric.externalAllocationId());
        assertEquals("79781901206", numeric.phoneNumber());
        assertEquals(new BigDecimal("1.2300"), numeric.cost());
        assertEquals("CNY", numeric.currency());
        assertEquals(NOW, numeric.allocatedAt());
        assertEquals(NOW.plus(Duration.ofMinutes(15)), numeric.expiresAt());
        verify(client).getNumber("230698");

        when(client.getNumber("230698")).thenReturn(json("""
                {"code":0,"msg":"","number":"79781901207","request_id":"REQ-230699"}
                """));
        assertEquals("REQ-230699", provider.acquireNumber(request("CNY")).externalAllocationId());
    }

    @Test
    void acquireFailsBeforePurchaseOnCurrencyMismatchAndReconcilesUnknownResults() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        LubanSmsProvider provider = provider(client, Clock.fixed(NOW, ZoneOffset.UTC));

        SmsProviderException mismatch = assertThrows(
                SmsProviderException.class, () -> provider.acquireNumber(request("USD")));
        assertEquals(SmsProviderFailureType.INVALID_REQUEST, mismatch.failureType());
        verifyNoInteractions(client);

        when(client.getNumber("230698")).thenReturn(json("""
                {"code":400,"msg":"unconfirmed business error"}
                """));
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN,
                () -> provider.acquireNumber(request("CNY")));

        when(client.getNumber("230698")).thenReturn(json("""
                {"code":0,"msg":"","number":"not-a-number","request_id":230698}
                """));
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN,
                () -> provider.acquireNumber(request("CNY")));
    }

    @Test
    void pollingHandlesWaitSuccessCursorAndStableDedupWithoutCodeInId() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        MutableClock clock = new MutableClock(NOW);
        LubanSmsProvider provider = provider(client, clock);
        when(client.getSms("230698")).thenReturn(json("{" + "\"code\":0,\"msg\":\"wait\"}"));

        SmsMessageBatch waiting = provider.pullMessages(query(null));
        assertTrue(waiting.messages().isEmpty());

        when(client.getSms("230698")).thenReturn(json("""
                {"code":0,"msg":"success","sms_code":"380682"}
                """));
        clock.set(NOW.plusSeconds(5));
        SmsMessageBatch first = provider.pullMessages(query(null));
        clock.set(NOW.plusSeconds(20));
        SmsMessageBatch replay = provider.pullMessages(query(null));

        assertEquals(1, first.messages().size());
        assertEquals("380682", first.messages().getFirst().content());
        assertEquals(NOW.plusSeconds(5), first.messages().getFirst().receivedAt());
        assertEquals(first.messages().getFirst().externalMessageId(),
                replay.messages().getFirst().externalMessageId());
        assertEquals(first.messages().getFirst().receivedAt(), replay.messages().getFirst().receivedAt());
        assertFalse(first.messages().getFirst().externalMessageId().contains("380682"));
        assertTrue(provider.pullMessages(query(NOW.plusSeconds(5))).messages().isEmpty());
    }

    @Test
    void pollingMapsWrongStatusAndRejectsUnknownOrDriftedFields() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        LubanSmsProvider provider = provider(client, Clock.fixed(NOW, ZoneOffset.UTC));
        when(client.getSms("230698")).thenReturn(json("""
                {"code":400,"msg":"wrong_status"}
                """));
        assertFailure(SmsProviderFailureType.ALLOCATION_NOT_FOUND,
                () -> provider.pullMessages(query(null)));

        when(client.getSms("230698")).thenReturn(json("""
                {"code":0,"msg":"unexpected"}
                """));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE,
                () -> provider.pullMessages(query(null)));

        when(client.getSms("230698")).thenReturn(json("""
                {"code":0,"msg":"success","sms_code":380682}
                """));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE,
                () -> provider.pullMessages(query(null)));
    }

    @Test
    void cancellationRequiresExplicitSuccessAndNeverGuessesAlreadyClosed() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        LubanSmsProvider provider = provider(client, Clock.fixed(NOW, ZoneOffset.UTC));
        when(client.setStatusRejected("230698")).thenReturn(json("""
                {"code":0,"msg":"success"}
                """));

        var cancelled = provider.cancelAllocation(
                new SmsCancellationRequest("C-1", "ORDER-1", "230698"));
        assertEquals(SmsCancellationStatus.CANCELLED, cancelled.status());
        assertEquals(NOW, cancelled.observedAt());

        when(client.setStatusRejected("230698")).thenReturn(json("""
                {"code":400,"msg":"wrong_status"}
                """));
        assertFailure(SmsProviderFailureType.OUTCOME_UNKNOWN, () -> provider.cancelAllocation(
                new SmsCancellationRequest("C-2", "ORDER-1", "230698")));
    }

    @Test
    void generalSmsUsesPhoneAndKeywordForAcquisitionPollingAndRelease() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        MutableClock clock = new MutableClock(NOW);
        LubanSmsProvider provider = provider(client, clock);
        when(client.getKeywordNumber(null)).thenReturn(json("""
                {"code":0,"msg":"","phone":"18888888888"}
                """));

        SmsNumberAllocation allocation = provider.acquireNumber(generalRequest());
        assertEquals("KEYWORD:18888888888", allocation.externalAllocationId());
        assertEquals("18888888888", allocation.phoneNumber());

        when(client.getKeywordSms("18888888888", "网易")).thenReturn(json("""
                {"code":400,"msg":"尚未收到短信,请稍后重试"}
                """));
        assertTrue(provider.pullMessages(generalQuery()).messages().isEmpty());

        when(client.getKeywordSms("18888888888", "网易")).thenReturn(json("""
                {"code":0,"msg":"【网易】您的登录通知已经送达。"}
                """));
        clock.set(NOW.plusSeconds(8));
        SmsMessageBatch received = provider.pullMessages(generalQuery());
        assertEquals("【网易】您的登录通知已经送达。", received.messages().getFirst().content());

        when(client.delKeywordNumber("18888888888")).thenReturn(json("""
                {"code":0,"msg":""}
                """));
        var cancelled = provider.cancelAllocation(new SmsCancellationRequest(
                "C-GENERAL", "ORDER-1", "KEYWORD:18888888888", SmsProductMode.GENERAL_SMS));
        assertEquals(SmsCancellationStatus.CANCELLED, cancelled.status());
        verify(client).delKeywordNumber("18888888888");
    }

    private LubanSmsProvider provider(LubanApiClient client, Clock clock) {
        return new LubanSmsProvider(client, properties(), clock);
    }

    private LubanProviderProperties properties() {
        return new LubanProviderProperties(
                true,
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                4096,
                5,
                Duration.ofMinutes(15),
                "CNY",
                Duration.ofSeconds(3));
    }

    private SmsNumberAcquisitionRequest request(String currency) {
        return new SmsNumberAcquisitionRequest(
                "REQ-1",
                "ORDER-1",
                99L,
                "230698",
                new BigDecimal("1.2300"),
                currency,
                "US",
                "TELEGRAM",
                null,
                "ATTEMPT-1",
                NOW.plusSeconds(60));
    }

    private SmsMessageQuery query(Instant receivedAfter) {
        return new SmsMessageQuery(
                "PULL-1", "ORDER-1", "230698", receivedAfter, 20);
    }

    private SmsNumberAcquisitionRequest generalRequest() {
        return new SmsNumberAcquisitionRequest(
                "REQ-GENERAL", "ORDER-1", 100L, "GENERAL_SMS",
                new BigDecimal("0.4300"), "CNY", "CN", "GENERAL",
                null, "ATTEMPT-GENERAL", NOW.plusSeconds(60),
                SmsProductMode.GENERAL_SMS, "网易");
    }

    private SmsMessageQuery generalQuery() {
        return new SmsMessageQuery(
                "PULL-GENERAL", "ORDER-1", "KEYWORD:18888888888",
                null, 20, SmsProductMode.GENERAL_SMS, "网易");
    }

    private JsonNode json(String value) throws Exception {
        return objectMapper.readTree(value);
    }

    private static void assertFailure(SmsProviderFailureType expected, ProviderCall call) {
        SmsProviderException exception = assertThrows(SmsProviderException.class, call::execute);
        assertEquals(expected, exception.failureType());
    }

    @FunctionalInterface
    private interface ProviderCall {
        void execute() throws SmsProviderException;
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        private MutableClock(Instant initial) {
            current = new AtomicReference<>(initial);
        }

        void set(Instant value) {
            current.set(value);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }
}
