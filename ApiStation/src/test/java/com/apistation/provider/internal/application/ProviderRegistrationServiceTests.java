package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import com.apistation.provider.internal.domain.ProviderProductMapping;
import com.apistation.provider.internal.domain.ProviderProductMappingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProviderRegistrationServiceTests {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 8, 7, 20, 0);

    @Test
    void assignedOrderKeepsOriginalProviderAfterItEntersMaintenance() {
        ProviderRecord assigned = provider("LUBAN", 31L);
        assigned.enterMaintenance();
        ProviderRecordRepository repository = mock(ProviderRecordRepository.class);
        ProviderProductMappingRepository mappings = mock(ProviderProductMappingRepository.class);
        when(repository.findById(31L)).thenReturn(Optional.of(assigned));

        ProviderSelection selection = new ProviderRegistrationService(repository, mappings)
                .requireForOrder(31L);

        assertEquals(31L, selection.providerId());
        assertEquals("LUBAN", selection.providerCode());
    }

    @Test
    void newOrdersUseTheirSkuMappingsWhileMultipleProvidersAreActive() {
        ProviderRecord luban = provider("LUBAN", 31L);
        ProviderRecord haozhuma = provider("HAOZHUMA", 32L);
        ProviderRecordRepository repository = mock(ProviderRecordRepository.class);
        ProviderProductMappingRepository mappings = mock(ProviderProductMappingRepository.class);
        when(repository.findById(31L)).thenReturn(Optional.of(luban));
        when(repository.findById(32L)).thenReturn(Optional.of(haozhuma));
        when(mappings.findActiveBySku(41L)).thenReturn(List.of(mapping(31L, 41L, "101")));
        when(mappings.findActiveBySku(42L)).thenReturn(List.of(mapping(32L, 42L, "202")));
        ProviderRegistrationService service = new ProviderRegistrationService(repository, mappings);

        assertEquals("LUBAN", service.requireForOrder(null, 41L).providerCode());
        assertEquals("HAOZHUMA", service.requireForOrder(null, 42L).providerCode());

        haozhuma.enterMaintenance();
        assertThrows(IllegalStateException.class, () -> service.requireForOrder(null, 42L));
    }

    private static ProviderRecord provider(String code, long id) {
        ProviderRecord provider = ProviderRecord.mock(code, NOW);
        if (!"MOCK".equals(code)) {
            ReflectionTestUtils.setField(provider, "providerType", "HTTP_API");
        }
        ReflectionTestUtils.setField(provider, "id", id);
        return provider;
    }

    private static ProviderProductMapping mapping(long providerId, long skuId, String externalCode) {
        return ProviderProductMapping.create(
                providerId, skuId, externalCode, new BigDecimal("1.0000"),
                "CNY", 0, "ACTIVE");
    }
}
