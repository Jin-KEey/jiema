package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderMappingSnapshot;
import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProviderProductMappingResolverTests {

    @Test
    void mockUsesInternalZeroCostSnapshotWithoutDatabaseMapping() {
        AtomicBoolean queried = new AtomicBoolean();
        ProviderProductMappingResolver resolver = new ProviderProductMappingResolver((provider, sku) -> {
            queried.set(true);
            return List.of();
        });

        ProviderMappingSnapshot result = resolver.resolveForNewAttempt("MOCK", 1L, 99L);

        assertNull(result.mappingId());
        assertEquals("MOCK-SKU-99", result.externalProductCode());
        assertEquals(new BigDecimal("0.0000"), result.quotedCost());
        assertEquals("CNY", result.currency());
        assertFalse(queried.get());
    }

    @Test
    void realProviderRequiresExactlyOneActiveMapping() {
        ProviderProductMappingRepository none = (provider, sku) -> List.of();
        assertThrows(ProviderProductMappingUnavailableException.class, () ->
                new ProviderProductMappingResolver(none)
                        .resolveForNewAttempt("LUBAN", 2L, 99L));

        ProviderProductMapping first = mapping(10L, "20001", "1.2300", "CNY");
        ProviderProductMapping second = mapping(11L, "20002", "1.2500", "CNY");
        ProviderProductMappingRepository duplicate = (provider, sku) -> List.of(first, second);
        assertThrows(ProviderProductMappingUnavailableException.class, () ->
                new ProviderProductMappingResolver(duplicate)
                        .resolveForNewAttempt("LUBAN", 2L, 99L));
    }

    @Test
    void realProviderReturnsLosslessSnapshot() {
        ProviderProductMapping mapping = mapping(10L, "230698", "1.2300", "USD");
        ProviderProductMappingResolver resolver = new ProviderProductMappingResolver(
                (provider, sku) -> List.of(mapping));

        ProviderMappingSnapshot result = resolver.resolveForNewAttempt("LUBAN", 2L, 99L);

        assertEquals(10L, result.mappingId());
        assertEquals("230698", result.externalProductCode());
        assertEquals(new BigDecimal("1.2300"), result.quotedCost());
        assertEquals("USD", result.currency());
    }

    private static ProviderProductMapping mapping(
            long id,
            String externalCode,
            String cost,
            String currency) {
        ProviderProductMapping mapping = mock(ProviderProductMapping.class);
        when(mapping.id()).thenReturn(id);
        when(mapping.externalProductCode()).thenReturn(externalCode);
        when(mapping.providerCost()).thenReturn(new BigDecimal(cost));
        when(mapping.currency()).thenReturn(currency);
        return mapping;
    }
}
