package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LubanProviderHistoryReaderTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void readsOnlyControlledReconciliationFactsAndRedactsReferenceFromDiagnostics() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.smsHistory("zh", 2)).thenReturn(objectMapper.readTree("""
                {"code":0,"msg":[{
                  "request_id":230698,
                  "country":"US",
                  "service":"telegram",
                  "time":"2026-08-04 20:00:00",
                  "number":"79781901206",
                  "cost":"1.2300",
                  "sms_code":"380682",
                  "provider":"upstream-a",
                  "status":"success",
                  "country_code":"1"
                }]}
                """));
        LubanProviderHistoryReader reader = new LubanProviderHistoryReader(client, properties());

        var result = reader.readPage("zh", 2);

        assertEquals(1, result.size());
        assertEquals("230698", result.getFirst().externalAllocationId());
        assertEquals("success", result.getFirst().status());
        assertEquals(new BigDecimal("1.2300"), result.getFirst().cost());
        assertEquals("CNY", result.getFirst().currency());
        assertEquals(true, result.getFirst().hasSmsCode());
        String diagnostic = result.getFirst().toString();
        assertFalse(diagnostic.contains("230698"));
        assertFalse(diagnostic.contains("79781901206"));
        assertFalse(diagnostic.contains("380682"));
        verify(client).smsHistory("zh", 2);
    }

    @Test
    void rejectsBusinessErrorsFieldDriftAndLossyCost() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        LubanProviderHistoryReader reader = new LubanProviderHistoryReader(client, properties());
        when(client.smsHistory("en", 1)).thenReturn(objectMapper.readTree(
                "{\"code\":400,\"msg\":\"upstream detail\"}"));
        assertInvalid(() -> reader.readPage("en", 1));

        when(client.smsHistory("en", 1)).thenReturn(objectMapper.readTree(
                "{\"code\":4294967296,\"msg\":[]}"));
        assertInvalid(() -> reader.readPage("en", 1));

        when(client.smsHistory("en", 1)).thenReturn(objectMapper.readTree("""
                {"code":0,"msg":[{"request_id":{},"status":"success","cost":"1.0000"}]}
                """));
        assertInvalid(() -> reader.readPage("en", 1));

        when(client.smsHistory("en", 1)).thenReturn(objectMapper.readTree("""
                {"code":0,"msg":[{"request_id":"x","status":"success","cost":"0.00001"}]}
                """));
        assertInvalid(() -> reader.readPage("en", 1));
    }

    private static LubanProviderProperties properties() {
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

    private static void assertInvalid(ProviderCall call) {
        SmsProviderException exception = assertThrows(SmsProviderException.class, call::execute);
        assertEquals(SmsProviderFailureType.INVALID_RESPONSE, exception.failureType());
        assertFalse(exception.getMessage().contains("upstream detail"));
    }

    @FunctionalInterface
    private interface ProviderCall {
        void execute() throws SmsProviderException;
    }
}
