package com.apistation.provider.internal.application;

import com.apistation.provider.internal.domain.ProviderFlowCandidate;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.internal.domain.ProviderFlowCandidateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class SmsOrderFlowJob {

    private static final Logger log = LoggerFactory.getLogger(SmsOrderFlowJob.class);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ProviderFlowCandidateRepository candidateRepository;
    private final SmsOrderFlowService flowService;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public SmsOrderFlowJob(
            ProviderFlowCandidateRepository candidateRepository,
            SmsOrderFlowService flowService,
            OperationalMetrics operationalMetrics) {
        this.candidateRepository = candidateRepository;
        this.flowService = flowService;
        this.operationalMetrics = operationalMetrics;
    }

    public SmsOrderFlowJob(
            ProviderFlowCandidateRepository candidateRepository,
            SmsOrderFlowService flowService) {
        this(candidateRepository, flowService, OperationalMetrics.noop());
    }

    public SmsOrderFlowRunResult runOnce(int batchSize) {
        if (batchSize <= 0 || batchSize > 500) {
            throw new IllegalArgumentException("batchSize must be between 1 and 500");
        }
        try {
            return executeRun(batchSize);
        } catch (RuntimeException exception) {
            operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "ERROR", 1);
            throw exception;
        }
    }

    private SmsOrderFlowRunResult executeRun(int batchSize) {
        List<ProviderFlowCandidate> candidates = candidateRepository.findReady(
                LocalDateTime.now(BUSINESS_ZONE), batchSize);
        int completed = 0;
        int waiting = 0;
        int retryPending = 0;
        int failed = 0;
        int terminal = 0;
        int errors = 0;
        for (ProviderFlowCandidate candidate : candidates) {
            try {
                SmsOrderFlowOutcome outcome = flowService.execute(
                        candidate.orderNo(), candidate.assignedProviderId(),
                        candidate.productSkuId()).outcome();
                switch (outcome) {
                    case COMPLETED -> completed++;
                    case WAITING_MESSAGE -> waiting++;
                    case RETRY_PENDING -> retryPending++;
                    case FAILED -> failed++;
                    case TERMINAL -> terminal++;
                }
            } catch (RuntimeException exception) {
                errors++;
                log.warn("sms_order_flow_failed error_type={}", exception.getClass().getSimpleName());
            }
        }
        SmsOrderFlowRunResult result = new SmsOrderFlowRunResult(
                candidates.size(), completed, waiting, retryPending, failed, terminal, errors);
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "COMPLETED", result.completed());
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "WAITING", result.waiting());
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "RETRY_PENDING", result.retryPending());
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "FAILED", result.failed());
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "TERMINAL", result.terminal());
        operationalMetrics.recordJobItems("SMS_ORDER_FLOW", "ERROR", result.errors());
        log.info(
                "sms_order_flow_run_completed scanned={} completed={} waiting={} retry_pending={} failed={} terminal={} errors={}",
                result.scanned(), result.completed(), result.waiting(), result.retryPending(),
                result.failed(), result.terminal(), result.errors());
        return result;
    }
}
