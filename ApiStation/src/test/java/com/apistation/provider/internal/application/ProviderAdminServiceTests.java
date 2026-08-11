package com.apistation.provider.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.provider.api.ProviderErrorCode;
import com.apistation.provider.internal.domain.ProviderRecord;
import com.apistation.provider.internal.domain.ProviderRecordRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProviderAdminServiceTests {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 8, 7, 20, 0);

    @Test
    void activatingProviderKeepsOtherSupplierProductsAvailable() {
        ProviderRecord selected = ProviderRecord.mock("MOCK", NOW);
        selected.deactivate();
        ProviderRecord previous = ProviderRecord.mock("PREVIOUS", NOW);
        Fixture fixture = fixture(List.of(previous, selected), Set.of("MOCK"));

        ProviderAdminSnapshot snapshot = fixture.service().changeStatus(
                new ProviderStatusChangeCommand("mock", "ACTIVE", 0L, "切换到备用供应商"));

        assertEquals(null, snapshot.activeProviderCode());
        assertFalse(snapshot.routingPaused());
        assertEquals("ACTIVE", previous.status());
        assertEquals("ACTIVE", selected.status());
        assertTrue(snapshot.providers().stream()
                .filter(ProviderAdminItem::selectedForNewOrders)
                .map(ProviderAdminItem::providerCode)
                .collect(java.util.stream.Collectors.toSet())
                .containsAll(Set.of("PREVIOUS", "MOCK")));
        verify(fixture.repository()).flush();
    }

    @Test
    void maintenancePausesOnlyNewOrderRouting() {
        ProviderRecord selected = ProviderRecord.mock("MOCK", NOW);
        Fixture fixture = fixture(List.of(selected), Set.of());

        ProviderAdminSnapshot snapshot = fixture.service().changeStatus(
                new ProviderStatusChangeCommand("MOCK", "MAINTENANCE", 0L, "上游计划维护"));

        assertTrue(snapshot.routingPaused());
        assertEquals(null, snapshot.activeProviderCode());
        assertEquals("MAINTENANCE", selected.status());
    }

    @Test
    void rejectsStaleVersionAndRuntimeUnavailableProvider() {
        ProviderRecord selected = ProviderRecord.mock("MOCK", NOW);
        Fixture stale = fixture(List.of(selected), Set.of("MOCK"));

        BusinessException conflict = assertThrows(BusinessException.class, () ->
                stale.service().changeStatus(new ProviderStatusChangeCommand(
                        "MOCK", "ACTIVE", 1L, "并发状态校验")));
        assertEquals(ProviderErrorCode.PROVIDER_STATUS_CONFLICT, conflict.errorCode());

        Fixture unavailable = fixture(List.of(selected), Set.of());
        BusinessException unavailableError = assertThrows(BusinessException.class, () ->
                unavailable.service().changeStatus(new ProviderStatusChangeCommand(
                        "MOCK", "ACTIVE", 0L, "恢复当前供应商")));
        assertEquals(ProviderErrorCode.PROVIDER_NOT_AVAILABLE, unavailableError.errorCode());
    }

    private static Fixture fixture(List<ProviderRecord> providers, Set<String> runtimeCodes) {
        ProviderRecordRepository repository = mock(ProviderRecordRepository.class);
        SmsProviderRegistry registry = mock(SmsProviderRegistry.class);
        when(repository.findAllForUpdate()).thenReturn(providers);
        when(registry.providerCodes()).thenReturn(runtimeCodes);
        return new Fixture(new ProviderAdminService(repository, registry), repository);
    }

    private record Fixture(
            ProviderAdminService service,
            ProviderRecordRepository repository) {
    }
}
