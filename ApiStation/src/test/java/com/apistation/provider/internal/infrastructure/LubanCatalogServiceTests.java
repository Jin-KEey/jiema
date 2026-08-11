package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LubanCatalogServiceTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parsesCountriesWithoutChangingLocalMasterData() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.countries()).thenReturn(json("""
                {"code":0,"msg":[
                  {"id":1,"name_en":"United States","name_zh":"美国","code":"1"},
                  {"id":"44","name_en":"United Kingdom","name_cn":"英国","code":"44"}
                ]}
                """));

        List<LubanCountryCatalogEntry> result = service(client, 3).countries();

        assertEquals(2, result.size());
        assertEquals(1L, result.getFirst().id());
        assertEquals("美国", result.getFirst().nameCn());
        assertEquals("44", result.get(1).callingCode());
        verify(client).countries();
    }

    @Test
    void readsServicePagesUntilExplicitEmptyPageAndPreservesMoney() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.list("US", "telegram", "zh", 1)).thenReturn(json("""
                {"code":0,"msg":[
                  {"service_id":230698,"service_name":"Telegram","provider":"provider-a","cost":"1.2300"},
                  {"service_id":"230699","service_name":"Telegram","provider":"provider-b","cost":2.5}
                ]}
                """));
        when(client.list("US", "telegram", "zh", 2))
                .thenReturn(json("{" + "\"code\":0,\"msg\":[]}"));

        List<LubanServiceCatalogEntry> result = service(client, 3)
                .services("US", "telegram", "zh");

        assertEquals(2, result.size());
        assertEquals("230698", result.getFirst().serviceId());
        assertEquals("Telegram", result.getFirst().serviceName());
        assertEquals(new BigDecimal("1.2300"), result.getFirst().cost());
        assertEquals(new BigDecimal("2.5000"), result.get(1).cost());
        verify(client).list("US", "telegram", "zh", 2);
    }

    @Test
    void duplicateAndInvalidCostFailClosedWhilePaginationRemainsBounded() throws Exception {
        LubanApiClient duplicateClient = mock(LubanApiClient.class);
        when(duplicateClient.list("US", "x", "zh", 1)).thenReturn(json("""
                {"code":0,"msg":[
                  {"service_id":"1","service_name":"x","provider":"a","cost":"1.0000"},
                  {"service_id":1,"service_name":"x","provider":"b","cost":"1.0000"}
                ]}
                """));
        assertInvalid(() -> service(duplicateClient, 2).services("US", "x", "zh"));

        LubanApiClient precisionClient = mock(LubanApiClient.class);
        when(precisionClient.list("US", "x", "zh", 1)).thenReturn(json("""
                {"code":0,"msg":[{"service_id":"1","service_name":"x","provider":"a","cost":"0.00001"}]}
                """));
        assertInvalid(() -> service(precisionClient, 2).services("US", "x", "zh"));

        LubanApiClient endlessClient = mock(LubanApiClient.class);
        when(endlessClient.list("US", "x", "zh", 1)).thenReturn(json("""
                {"code":0,"msg":[{"service_id":"1","service_name":"x","provider":"a","cost":"1.0000"}]}
                """));
        when(endlessClient.list("US", "x", "zh", 2)).thenReturn(json("""
                {"code":0,"msg":[{"service_id":"2","service_name":"x","provider":"a","cost":"1.0000"}]}
                """));
        List<LubanServiceCatalogEntry> bounded = service(endlessClient, 2)
                .services("US", "x", "zh");
        assertEquals(2, bounded.size());
    }

    @Test
    void businessErrorAndDuplicateCountryKeysAreRejectedWithoutRawMessage() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.countries()).thenReturn(json("""
                {"code":400,"msg":"not-a-test-secret"}
                """));
        SmsProviderException error = assertThrows(
                SmsProviderException.class, () -> service(client, 2).countries());
        assertEquals(SmsProviderFailureType.INVALID_RESPONSE, error.failureType());

        when(client.countries()).thenReturn(json("""
                {"code":0,"msg":[
                  {"id":1,"name_en":"A","name_cn":"甲","code":"1"},
                  {"id":1,"name_en":"B","name_cn":"乙","code":"2"}
                ]}
                """));
        assertInvalid(() -> service(client, 2).countries());
    }

    @Test
    void duplicateCountryQueryCodesAreCollapsedBecauseLubanPublishesDisplayVariants() throws Exception {
        LubanApiClient client = mock(LubanApiClient.class);
        when(client.countries()).thenReturn(json("""
                {"code":0,"msg":[
                  {"id":1,"name_en":"USA","name_zh":"美国","code":"US"},
                  {"id":2,"name_en":"USA(Physics)","name_zh":"美国(实体卡)","code":"US"}
                ]}
                """));

        List<LubanCountryCatalogEntry> result = service(client, 2).countries();

        assertEquals(1, result.size());
        assertEquals("USA", result.getFirst().nameEn());
        assertEquals("US", result.getFirst().callingCode());
    }

    private LubanCatalogService service(LubanApiClient client, int maxPages) {
        return new LubanCatalogService(client, new LubanProviderProperties(
                true,
                Duration.ofSeconds(1),
                Duration.ofSeconds(2),
                4096,
                maxPages,
                Duration.ofMinutes(15),
                "CNY",
                Duration.ofSeconds(3)));
    }

    private JsonNode json(String value) throws Exception {
        return objectMapper.readTree(value);
    }

    private static void assertInvalid(ProviderCall call) {
        SmsProviderException exception = assertThrows(SmsProviderException.class, call::execute);
        assertEquals(SmsProviderFailureType.INVALID_RESPONSE, exception.failureType());
    }

    @FunctionalInterface
    private interface ProviderCall {
        void execute() throws SmsProviderException;
    }
}
