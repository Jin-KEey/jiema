package com.apistation.provider.internal.application;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderCapabilities;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.internal.domain.ProviderReleaseCandidate;
import com.apistation.provider.internal.domain.ProviderReleaseCandidateRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProviderReleaseJobTests {

    @Test
    void outcomeUnknownIsQuarantinedAndNotReleasedOrRetried() throws Exception {
        Fixture fixture = fixture();
        when(fixture.transaction().claim(9L)).thenReturn(true);
        doThrow(new SmsProviderException(
                "LUBAN", SmsProviderFailureType.OUTCOME_UNKNOWN, null))
                .when(fixture.provider()).cancelAllocation(any(SmsCancellationRequest.class));

        ProviderReleaseRunResult result = fixture.job().runOnce(20);

        assertEquals(1, result.outcomeUnknown());
        assertEquals(0, result.released());
        verify(fixture.transaction()).markOutcomeUnknown(9L);
        verify(fixture.transaction(), never()).markReleased(9L);
        verify(fixture.provider()).cancelAllocation(any(SmsCancellationRequest.class));
    }

    @Test
    void claimedFactThatIsNoLongerActiveSkipsProviderCall() throws Exception {
        Fixture fixture = fixture();
        when(fixture.transaction().claim(9L)).thenReturn(false);

        ProviderReleaseRunResult result = fixture.job().runOnce(20);

        assertEquals(1, result.skipped());
        verify(fixture.provider(), never()).cancelAllocation(any(SmsCancellationRequest.class));
    }

    @Test
    void adapterWithoutCancellationCapabilityDoesNotScan() {
        Fixture fixture = fixture();
        when(fixture.provider().capabilities())
                .thenReturn(new SmsProviderCapabilities(false, false, true));

        assertEquals(0, fixture.job().runOnce(20).scanned());
        verify(fixture.repository(), never()).findReady("LUBAN", 20);
    }

    private static Fixture fixture() {
        SmsProviderRegistry registry = mock(SmsProviderRegistry.class);
        ProviderRegistrationService registration = mock(ProviderRegistrationService.class);
        ProviderReleaseCandidateRepository repository = mock(ProviderReleaseCandidateRepository.class);
        ProviderReleaseTransaction transaction = mock(ProviderReleaseTransaction.class);
        OperationalMetrics metrics = mock(OperationalMetrics.class);
        SmsProvider provider = mock(SmsProvider.class);
        when(provider.providerCode()).thenReturn("LUBAN");
        when(provider.capabilities()).thenReturn(new SmsProviderCapabilities(true, false, true));
        when(registry.providers()).thenReturn(List.of(provider));
        when(registration.requireRegistered("LUBAN")).thenReturn(2L);
        when(repository.findReady("LUBAN", 20)).thenReturn(List.of(
                new ProviderReleaseCandidate(9L, "ORDER-1", "230698", "LUBAN")));
        ProviderReleaseJob job = new ProviderReleaseJob(
                registry, registration, repository, transaction, metrics);
        return new Fixture(job, provider, repository, transaction);
    }

    private record Fixture(
            ProviderReleaseJob job,
            SmsProvider provider,
            ProviderReleaseCandidateRepository repository,
            ProviderReleaseTransaction transaction) {
    }
}
