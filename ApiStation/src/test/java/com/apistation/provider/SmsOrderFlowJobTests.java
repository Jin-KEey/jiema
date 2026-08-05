package com.apistation.provider;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.internal.application.SmsOrderFlowJob;
import com.apistation.provider.internal.application.SmsOrderFlowService;
import com.apistation.provider.internal.domain.ProviderFlowCandidateRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SmsOrderFlowJobTests {

    @Mock private ProviderFlowCandidateRepository candidateRepository;
    @Mock private SmsOrderFlowService flowService;
    @Mock private OperationalMetrics operationalMetrics;

    @Test
    void wholeRunFailureIsMeasuredAndStillPropagated() {
        when(candidateRepository.findReady(any(), anyInt()))
                .thenThrow(new IllegalStateException("controlled repository failure"));
        SmsOrderFlowJob job = new SmsOrderFlowJob(
                candidateRepository, flowService, operationalMetrics);

        assertThrows(IllegalStateException.class, () -> job.runOnce(10));

        verify(operationalMetrics).recordJobItems("SMS_ORDER_FLOW", "ERROR", 1);
    }
}
