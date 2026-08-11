package com.apistation.provider.internal.application;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.provider.api.SmsCancellationRequest;
import com.apistation.provider.api.SmsCancellationStatus;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderFailureType;
import com.apistation.provider.internal.domain.ProviderReleaseCandidate;
import com.apistation.provider.internal.domain.ProviderReleaseCandidateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

@Service
public class ProviderReleaseJob {

    private static final Logger log = LoggerFactory.getLogger(ProviderReleaseJob.class);

    private final SmsProviderRegistry providerRegistry;
    private final ProviderRegistrationService providerRegistration;
    private final ProviderReleaseCandidateRepository candidateRepository;
    private final ProviderReleaseTransaction transaction;
    private final OperationalMetrics operationalMetrics;

    public ProviderReleaseJob(
            SmsProviderRegistry providerRegistry,
            ProviderRegistrationService providerRegistration,
            ProviderReleaseCandidateRepository candidateRepository,
            ProviderReleaseTransaction transaction,
            OperationalMetrics operationalMetrics) {
        this.providerRegistry = providerRegistry;
        this.providerRegistration = providerRegistration;
        this.candidateRepository = candidateRepository;
        this.transaction = transaction;
        this.operationalMetrics = operationalMetrics;
    }

    public ProviderReleaseRunResult runOnce(int batchSize) {
        if (batchSize <= 0 || batchSize > 500) {
            throw new IllegalArgumentException("batchSize must be between 1 and 500");
        }
        try {
            ProviderReleaseRunResult total = emptyResult();
            int remaining = batchSize;
            for (SmsProvider provider : providerRegistry.providers()) {
                providerRegistration.requireRegistered(provider.providerCode());
                if (!provider.capabilities().cancellationSupported()) {
                    continue;
                }
                ProviderReleaseRunResult current = execute(provider, remaining);
                total = combine(total, current);
                remaining -= current.scanned();
                if (remaining <= 0) {
                    break;
                }
            }
            return total;
        } catch (RuntimeException exception) {
            operationalMetrics.recordJobItems("PROVIDER_RELEASE", "ERROR", 1);
            throw exception;
        }
    }

    private static ProviderReleaseRunResult emptyResult() {
        return new ProviderReleaseRunResult(0, 0, 0, 0, 0, 0);
    }

    private static ProviderReleaseRunResult combine(
            ProviderReleaseRunResult left,
            ProviderReleaseRunResult right) {
        return new ProviderReleaseRunResult(
                left.scanned() + right.scanned(),
                left.released() + right.released(),
                left.outcomeUnknown() + right.outcomeUnknown(),
                left.failed() + right.failed(),
                left.skipped() + right.skipped(),
                left.errors() + right.errors());
    }

    private ProviderReleaseRunResult execute(SmsProvider provider, int batchSize) {
        List<ProviderReleaseCandidate> candidates = candidateRepository.findReady(
                provider.providerCode(), batchSize);
        int released = 0;
        int outcomeUnknown = 0;
        int failed = 0;
        int skipped = 0;
        int errors = 0;
        for (ProviderReleaseCandidate candidate : candidates) {
            if (!transaction.claim(candidate.numberId())) {
                skipped++;
                continue;
            }
            long startedAt = System.nanoTime();
            try {
                var result = provider.cancelAllocation(new SmsCancellationRequest(
                        "RELEASE-" + candidate.numberId(),
                        candidate.orderNo(),
                        candidate.externalAllocationId(),
                        candidate.productType()));
                if (result.status() != SmsCancellationStatus.CANCELLED
                        && result.status() != SmsCancellationStatus.ALREADY_CLOSED) {
                    transaction.markOutcomeUnknown(candidate.numberId());
                    outcomeUnknown++;
                    record(provider, "OUTCOME_UNKNOWN", startedAt);
                } else {
                    transaction.markReleased(candidate.numberId());
                    released++;
                    record(provider, "SUCCESS", startedAt);
                }
            } catch (SmsProviderException exception) {
                if (requiresReconciliation(exception.failureType())) {
                    transaction.markOutcomeUnknown(candidate.numberId());
                    outcomeUnknown++;
                } else {
                    transaction.markFailed(candidate.numberId());
                    failed++;
                }
                record(provider, exception.failureType().name(), startedAt);
            } catch (RuntimeException exception) {
                try {
                    transaction.markOutcomeUnknown(candidate.numberId());
                    outcomeUnknown++;
                } catch (RuntimeException stateException) {
                    errors++;
                }
                record(provider, "INTERNAL_ERROR", startedAt);
                log.warn("provider_release_failed error_type={}", exception.getClass().getSimpleName());
            }
        }
        ProviderReleaseRunResult result = new ProviderReleaseRunResult(
                candidates.size(), released, outcomeUnknown, failed, skipped, errors);
        operationalMetrics.recordJobItems("PROVIDER_RELEASE", "RELEASED", released);
        operationalMetrics.recordJobItems("PROVIDER_RELEASE", "OUTCOME_UNKNOWN", outcomeUnknown);
        operationalMetrics.recordJobItems("PROVIDER_RELEASE", "FAILED", failed);
        operationalMetrics.recordJobItems("PROVIDER_RELEASE", "SKIPPED", skipped);
        operationalMetrics.recordJobItems("PROVIDER_RELEASE", "ERROR", errors);
        log.info(
                "provider_release_run_completed scanned={} released={} outcome_unknown={} failed={} skipped={} errors={}",
                result.scanned(), result.released(), result.outcomeUnknown(), result.failed(),
                result.skipped(), result.errors());
        return result;
    }

    private void record(SmsProvider provider, String outcome, long startedAt) {
        operationalMetrics.recordProviderCall(
                provider.providerCode(),
                "CANCEL_ALLOCATION",
                outcome,
                Duration.ofNanos(System.nanoTime() - startedAt));
    }

    private static boolean requiresReconciliation(SmsProviderFailureType type) {
        return type.retryDisposition() == com.apistation.provider.api.SmsProviderRetryDisposition.RECONCILE_FIRST;
    }
}
