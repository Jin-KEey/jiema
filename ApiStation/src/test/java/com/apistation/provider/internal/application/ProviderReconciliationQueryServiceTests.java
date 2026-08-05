package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderHistoryReader;
import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import com.apistation.provider.internal.domain.ProviderReconciliationSource;
import com.apistation.provider.internal.domain.ProviderReferenceHasher;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class ProviderReconciliationQueryServiceTests {

    @Test
    void correlatesLocalAndUpstreamFactsWithoutReturningRawExternalReference() throws Exception {
        String rawReference = "230698";
        ProviderReconciliationSource local = new ProviderReconciliationSource(
                "LUBAN", rawReference, "RELEASE_OUTCOME_UNKNOWN",
                new BigDecimal("1.2300"), "CNY", false,
                LocalDateTime.parse("2026-08-04T20:00:00"));
        ProviderReconciliationSource upstream = new ProviderReconciliationSource(
                "LUBAN", rawReference, "success",
                new BigDecimal("1.2300"), "CNY", true, null);
        ProviderReconciliationRepository repository = (provider, limit) -> List.of(local);
        ProviderHistoryReader history = (language, page) -> List.of(upstream);
        ProviderReferenceHasher hasher = (provider, reference) -> "safe-correlation-7f19";
        ProviderReconciliationQueryService service = new ProviderReconciliationQueryService(
                repository, history, hasher);

        ProviderReconciliationReport report = service.report(" ZH ", 2, 25);

        assertEquals("safe-correlation-7f19", report.localPending().getFirst().correlationHash());
        assertEquals(report.localPending().getFirst().correlationHash(),
                report.upstreamHistory().getFirst().correlationHash());
        assertEquals("LOCAL_PENDING", report.localPending().getFirst().source());
        assertEquals("UPSTREAM_HISTORY", report.upstreamHistory().getFirst().source());
        assertFalse(report.toString().contains(rawReference));
    }

    @Test
    void validatesAllBoundsBeforeReadingLocalOrUpstreamState() {
        ProviderReconciliationRepository repository = mock(ProviderReconciliationRepository.class);
        ProviderHistoryReader history = mock(ProviderHistoryReader.class);
        ProviderReferenceHasher hasher = mock(ProviderReferenceHasher.class);
        ProviderReconciliationQueryService service = new ProviderReconciliationQueryService(
                repository, history, hasher);

        assertThrows(IllegalArgumentException.class, () -> service.report("fr", 1, 20));
        assertThrows(IllegalArgumentException.class, () -> service.report("en", 0, 20));
        assertThrows(IllegalArgumentException.class, () -> service.report("en", 1, 101));
        verifyNoInteractions(repository, history, hasher);
    }
}
