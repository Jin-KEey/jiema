package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsProductMode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HaozhumaSmsProviderTests {

    private static final Instant NOW = Instant.parse("2026-08-09T00:00:00Z");
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void declaresReceiveCodeCapabilitiesAndRejectsIndependentStatusQueries() throws Exception {
        HaozhumaApiClient client = mock(HaozhumaApiClient.class);
        HaozhumaSmsProvider provider = provider(client);

        assertEquals("HAOZHUMA", provider.providerCode());
        assertTrue(provider.capabilities().cancellationSupported());
        assertFalse(provider.capabilities().statusQuerySupported());
        assertTrue(provider.capabilities().messagePollingSupported());
        assertEquals(SmsProviderFailureType.UNSUPPORTED_OPERATION,
                assertThrows(com.apistation.provider.api.SmsProviderException.class,
                        () -> provider.queryAllocation(new com.apistation.provider.api.SmsAllocationQuery(
                                "Q-1", "ORDER-1", "HZ:22563:13800138000"))).failureType());
        verifyNoInteractions(client);
    }

    @Test
    void acquiresNumberUsingMappedSidAndPollsFullSmsThenReleases() throws Exception {
        HaozhumaApiClient client = mock(HaozhumaApiClient.class);
        HaozhumaSmsProvider provider = provider(client);
        when(client.getNumber("22563")).thenReturn(json("""
                {"code":0,"msg":"成功","sid":"22563","phone":"13800138000"}
                """));

        var allocation = provider.acquireNumber(request());
        assertEquals("HZ:22563:13800138000", allocation.externalAllocationId());
        assertEquals("13800138000", allocation.phoneNumber());
        assertEquals(NOW.plus(Duration.ofMinutes(20)), allocation.expiresAt());
        verify(client).getNumber("22563");

        when(client.getMessage("22563", "13800138000")).thenReturn(json("""
                {"code":-1,"msg":"暂未收到短信"}
                """));
        SmsMessageBatch waiting = provider.pullMessages(query(null));
        assertTrue(waiting.messages().isEmpty());

        when(client.getMessage("22563", "13800138000")).thenReturn(json("""
                {"code":0,"msg":"成功","sms":"【测试】您的验证码为：123456" ,"yzm":"123456"}
                """));
        SmsMessageBatch received = provider.pullMessages(query(null));
        assertEquals(1, received.messages().size());
        assertEquals("【测试】您的验证码为：123456", received.messages().getFirst().content());
        assertFalse(received.messages().getFirst().externalMessageId().contains("123456"));

        when(client.cancelRecv("22563", "13800138000")).thenReturn(json("""
                {"code":"200","msg":"success","data":"null"}
                """));
        var cancelled = provider.cancelAllocation(new SmsCancellationRequest(
                "C-1", "ORDER-1", allocation.externalAllocationId()));
        assertEquals(SmsCancellationStatus.CANCELLED, cancelled.status());
        verify(client).cancelRecv("22563", "13800138000");
    }

    @Test
    void failsClosedForUnsupportedProductsAndAmbiguousResponses() throws Exception {
        HaozhumaApiClient client = mock(HaozhumaApiClient.class);
        HaozhumaSmsProvider provider = provider(client);
        assertFailure(SmsProviderFailureType.PRODUCT_UNSUPPORTED,
                () -> provider.acquireNumber(new SmsNumberAcquisitionRequest(
                        "REQ-1", "ORDER-1", 1, "22563", new BigDecimal("1.0000"), "CNY",
                        "CN", "GENERAL", null, "ATTEMPT-1", NOW.plusSeconds(60),
                        SmsProductMode.GENERAL_SMS, "keyword")));
        verifyNoInteractions(client);

        when(client.getNumber("22563")).thenReturn(json("{\"code\":-1,\"msg\":\"没有库存\"}"));
        assertFailure(SmsProviderFailureType.NO_STOCK, () -> provider.acquireNumber(request()));

        when(client.getNumber("22563")).thenReturn(json("{\"code\":402,\"msg\":\"账号余额不足\"}"));
        assertFailure(SmsProviderFailureType.NO_STOCK, () -> provider.acquireNumber(request()));

        when(client.getMessage("22563", "13800138000")).thenReturn(json("{\"code\":0,\"msg\":\"成功\"}"));
        assertFailure(SmsProviderFailureType.INVALID_RESPONSE, () -> provider.pullMessages(query(null)));
    }

    @Test
    void passesOptionalDockingUidWhenAcquiringAConfiguredProject() throws Exception {
        HaozhumaApiClient client = mock(HaozhumaApiClient.class);
        HaozhumaSmsProvider provider = provider(client);
        when(client.getNumber("22563", "uid-22563")).thenReturn(json("""
                {"code":0,"sid":"22563","phone":"13800138000"}
                """));

        var allocation = provider.acquireNumber(new SmsNumberAcquisitionRequest(
                "REQ-UID", "ORDER-UID", 99L, "22563", new BigDecimal("1.2300"), "CNY",
                "CN", "NETEASE", null, "ATTEMPT-UID", NOW.plusSeconds(60),
                SmsProductMode.VERIFICATION_CODE, null, "uid-22563"));

        assertEquals("HZ:22563:13800138000", allocation.externalAllocationId());
        verify(client).getNumber("22563", "uid-22563");
    }

    private HaozhumaSmsProvider provider(HaozhumaApiClient client) {
        return new HaozhumaSmsProvider(client, new HaozhumaProviderProperties(
                true, HaozhumaProviderProperties.HAOZHUMA_BASE_URI,
                Duration.ofSeconds(1), Duration.ofSeconds(2), 4096,
                Duration.ofMinutes(20), "CNY", Duration.ofSeconds(3)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private SmsNumberAcquisitionRequest request() {
        return new SmsNumberAcquisitionRequest(
                "REQ-1", "ORDER-1", 99L, "22563", new BigDecimal("1.2300"), "CNY",
                "CN", "NETEASE", null, "ATTEMPT-1", NOW.plusSeconds(60));
    }

    private SmsMessageQuery query(Instant receivedAfter) {
        return new SmsMessageQuery("PULL-1", "ORDER-1", "HZ:22563:13800138000", receivedAfter, 20);
    }

    private JsonNode json(String value) throws Exception { return objectMapper.readTree(value); }

    private static void assertFailure(
            SmsProviderFailureType expected,
            ProviderCall call) {
        var exception = assertThrows(com.apistation.provider.api.SmsProviderException.class, call::execute);
        assertEquals(expected, exception.failureType());
    }

    @FunctionalInterface
    private interface ProviderCall { void execute() throws Exception; }
}
