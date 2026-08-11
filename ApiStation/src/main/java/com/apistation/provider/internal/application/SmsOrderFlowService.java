package com.apistation.provider.internal.application;

import com.apistation.message.api.ReceiveSmsCommand;
import com.apistation.message.api.ReceiveSmsResult;
import com.apistation.message.api.SensitiveTextProtector;
import com.apistation.message.api.SmsMessageReceiver;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.api.ProviderOrderContext;
import com.apistation.provider.api.SmsAllocationQuery;
import com.apistation.provider.api.SmsAllocationSnapshot;
import com.apistation.provider.api.SmsAllocationStatus;
import com.apistation.provider.api.SmsMessageBatch;
import com.apistation.provider.api.SmsMessageQuery;
import com.apistation.provider.api.SmsNumberAcquisitionRequest;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.api.SmsProvider;
import com.apistation.provider.api.SmsProviderException;
import com.apistation.provider.api.SmsProviderRetryDisposition;
import com.apistation.provider.api.SmsProductMode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.Duration;
import java.time.ZoneId;
import java.util.UUID;

@Service
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class SmsOrderFlowService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final String FAILURE_MESSAGE = "短信供应商未能完成当前订单";

    private final SmsProviderRegistry providerRegistry;
    private final ProviderRegistrationService providerRegistration;
    private final ProviderFlowTransaction transaction;
    private final SensitiveTextProtector sensitiveTextProtector;
    private final SmsMessageReceiver messageReceiver;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public SmsOrderFlowService(
            SmsProviderRegistry providerRegistry,
            ProviderRegistrationService providerRegistration,
            ProviderFlowTransaction transaction,
            SensitiveTextProtector sensitiveTextProtector,
            SmsMessageReceiver messageReceiver,
            OperationalMetrics operationalMetrics) {
        this.providerRegistry = providerRegistry;
        this.providerRegistration = providerRegistration;
        this.transaction = transaction;
        this.sensitiveTextProtector = sensitiveTextProtector;
        this.messageReceiver = messageReceiver;
        this.operationalMetrics = operationalMetrics;
    }

    public SmsOrderFlowService(
            SmsProviderRegistry providerRegistry,
            ProviderRegistrationService providerRegistration,
            ProviderFlowTransaction transaction,
            SensitiveTextProtector sensitiveTextProtector,
            SmsMessageReceiver messageReceiver) {
        this(providerRegistry, providerRegistration, transaction, sensitiveTextProtector,
                messageReceiver, OperationalMetrics.noop());
    }

    /**
     * 执行一次可重入流程。此方法故意不启用事务；每个数据库阶段由 transaction 使用独立短事务。
     */
    public SmsOrderFlowResult execute(String orderNo) {
        return execute(orderNo, null);
    }

    public SmsOrderFlowResult execute(String orderNo, Long assignedProviderId) {
        ProviderSelection selection = providerRegistration.requireForOrder(assignedProviderId);
        return executeWithSelection(orderNo, selection);
    }

    public SmsOrderFlowResult execute(
            String orderNo,
            Long assignedProviderId,
            Long productSkuId) {
        ProviderSelection selection = providerRegistration.requireForOrder(
                assignedProviderId, productSkuId);
        return executeWithSelection(orderNo, selection);
    }

    private SmsOrderFlowResult executeWithSelection(
            String orderNo,
            ProviderSelection selection) {
        SmsProvider smsProvider = providerRegistry.requireProvider(selection.providerCode());
        String providerCode = selection.providerCode();
        Long providerId = selection.providerId();
        ProviderFlowWorkItem work;
        try {
            work = transaction.prepare(orderNo, providerId, providerCode);
        } catch (ProviderProductMappingUnavailableException exception) {
            ProviderOrderContext failed = transaction.fail(
                    orderNo,
                    providerId,
                    "PROVIDER_PRODUCT_UNSUPPORTED",
                    FAILURE_MESSAGE);
            return result(failed, SmsOrderFlowOutcome.FAILED, 0);
        }
        if (isTerminal(work.order().status())) {
            return result(work.order(), SmsOrderFlowOutcome.TERMINAL, 0);
        }

        if (!work.hasAllocation()) {
            SmsNumberAllocation allocation;
            try {
                allocation = acquireNumber(smsProvider, providerCode, work);
            } catch (SmsProviderException exception) {
                return handleFailure(work.order(), providerId, exception);
            }
            work = transaction.persistAllocation(
                    work.order().orderNo(),
                    providerId,
                    allocation,
                    sensitiveTextProtector.protect(allocation.phoneNumber()));
            if (isTerminal(work.order().status())) {
                return result(work.order(), SmsOrderFlowOutcome.TERMINAL, 0);
            }
        }

        try {
            if (smsProvider.capabilities().statusQuerySupported()) {
                SmsAllocationSnapshot snapshot = queryAllocation(smsProvider, providerCode, new SmsAllocationQuery(
                        requestId("QUERY"), work.order().orderNo(), work.externalAllocationId()));
                if (snapshot.status() == SmsAllocationStatus.CANCELLED
                        || snapshot.status() == SmsAllocationStatus.EXPIRED
                        || snapshot.status() == SmsAllocationStatus.FAILED) {
                    ProviderOrderContext failed = transaction.fail(
                            work.order().orderNo(),
                            providerId,
                            "PROVIDER_" + snapshot.status().name(),
                            FAILURE_MESSAGE);
                    return result(failed, SmsOrderFlowOutcome.FAILED, 0);
                }
            }

            if (!smsProvider.capabilities().messagePollingSupported()) {
                return result(work.order(), SmsOrderFlowOutcome.WAITING_MESSAGE, 0);
            }

            SmsMessageBatch batch = pullMessages(smsProvider, providerCode, new SmsMessageQuery(
                    requestId("PULL"),
                    work.order().orderNo(),
                    work.externalAllocationId(),
                    null,
                    20,
                    SmsProductMode.valueOf(work.order().productType().name()),
                    work.order().receptionKeyword()));
            int processed = 0;
            for (var message : batch.messages()) {
                try {
                    ReceiveSmsResult received = messageReceiver.receive(new ReceiveSmsCommand(
                            message.providerCode(),
                            message.externalAllocationId(),
                            message.externalMessageId(),
                            message.content(),
                            message.receivedAt()));
                    operationalMetrics.recordMessageArrival(
                            providerCode,
                            received.replayed() ? "REPLAYED" : "SUCCESS",
                            arrivalDuration(work, message.receivedAt()));
                } catch (RuntimeException exception) {
                    operationalMetrics.recordMessageArrival(
                            providerCode, "FAILED", arrivalDuration(work, message.receivedAt()));
                    throw exception;
                }
                processed++;
            }
            if (processed > 0) {
                ProviderFlowWorkItem completed = transaction.prepare(orderNo, providerId, providerCode);
                return result(completed.order(), SmsOrderFlowOutcome.COMPLETED, processed);
            }
            return result(work.order(), SmsOrderFlowOutcome.WAITING_MESSAGE, 0);
        } catch (SmsProviderException exception) {
            return handleFailure(work.order(), providerId, exception);
        }
    }

    private SmsNumberAllocation acquireNumber(
            SmsProvider smsProvider,
            String providerCode,
            ProviderFlowWorkItem work) throws SmsProviderException {
        long startedAt = System.nanoTime();
        try {
            SmsNumberAllocation allocation = smsProvider.acquireNumber(acquisitionRequest(work));
            Duration duration = elapsed(startedAt);
            operationalMetrics.recordProviderCall(
                    providerCode, "ACQUIRE_NUMBER", "SUCCESS", duration);
            operationalMetrics.recordNumberAllocation(providerCode, "SUCCESS", duration);
            return allocation;
        } catch (SmsProviderException exception) {
            Duration duration = elapsed(startedAt);
            String outcome = exception.failureType().name();
            operationalMetrics.recordProviderCall(
                    providerCode, "ACQUIRE_NUMBER", outcome, duration);
            operationalMetrics.recordNumberAllocation(providerCode, "FAILED", duration);
            throw exception;
        } catch (RuntimeException exception) {
            Duration duration = elapsed(startedAt);
            operationalMetrics.recordProviderCall(
                    providerCode, "ACQUIRE_NUMBER", "INTERNAL_ERROR", duration);
            operationalMetrics.recordNumberAllocation(providerCode, "FAILED", duration);
            throw exception;
        }
    }

    private SmsAllocationSnapshot queryAllocation(
            SmsProvider smsProvider,
            String providerCode,
            SmsAllocationQuery query) throws SmsProviderException {
        long startedAt = System.nanoTime();
        try {
            SmsAllocationSnapshot result = smsProvider.queryAllocation(query);
            operationalMetrics.recordProviderCall(
                    providerCode, "QUERY_ALLOCATION", "SUCCESS", elapsed(startedAt));
            return result;
        } catch (SmsProviderException exception) {
            operationalMetrics.recordProviderCall(
                    providerCode, "QUERY_ALLOCATION", exception.failureType().name(), elapsed(startedAt));
            throw exception;
        } catch (RuntimeException exception) {
            operationalMetrics.recordProviderCall(
                    providerCode, "QUERY_ALLOCATION", "INTERNAL_ERROR", elapsed(startedAt));
            throw exception;
        }
    }

    private SmsMessageBatch pullMessages(
            SmsProvider smsProvider,
            String providerCode,
            SmsMessageQuery query) throws SmsProviderException {
        long startedAt = System.nanoTime();
        try {
            SmsMessageBatch result = smsProvider.pullMessages(query);
            operationalMetrics.recordProviderCall(
                    providerCode, "PULL_MESSAGES", "SUCCESS", elapsed(startedAt));
            return result;
        } catch (SmsProviderException exception) {
            operationalMetrics.recordProviderCall(
                    providerCode, "PULL_MESSAGES", exception.failureType().name(), elapsed(startedAt));
            throw exception;
        } catch (RuntimeException exception) {
            operationalMetrics.recordProviderCall(
                    providerCode, "PULL_MESSAGES", "INTERNAL_ERROR", elapsed(startedAt));
            throw exception;
        }
    }

    private static Duration arrivalDuration(ProviderFlowWorkItem work, Instant receivedAt) {
        if (work.allocatedAt() == null) {
            return Duration.ZERO;
        }
        return Duration.between(
                work.allocatedAt().atZone(BUSINESS_ZONE).toInstant(), receivedAt);
    }

    private static Duration elapsed(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt);
    }

    private SmsOrderFlowResult handleFailure(
            ProviderOrderContext order,
            Long providerId,
            SmsProviderException exception) {
        String code = "PROVIDER_" + exception.failureType().name();
        SmsProviderRetryDisposition disposition = exception.failureType().retryDisposition();
        if (disposition == SmsProviderRetryDisposition.DO_NOT_RETRY
                || disposition == SmsProviderRetryDisposition.TRY_ANOTHER_PROVIDER) {
            ProviderOrderContext failed = transaction.fail(
                    order.orderNo(), providerId, code, FAILURE_MESSAGE);
            return result(failed, SmsOrderFlowOutcome.FAILED, 0);
        }
        ProviderOrderContext pending = transaction.markPending(
                order.orderNo(), providerId, code, FAILURE_MESSAGE);
        return result(pending, SmsOrderFlowOutcome.RETRY_PENDING, 0);
    }

    private static SmsNumberAcquisitionRequest acquisitionRequest(ProviderFlowWorkItem work) {
        Instant deadline = work.order().expiresAt().atZone(BUSINESS_ZONE).toInstant();
        return new SmsNumberAcquisitionRequest(
                work.requestId(),
                work.order().orderNo(),
                work.order().productSkuId(),
                work.externalProductCode(),
                work.quotedCost(),
                work.currency(),
                work.order().countryCode(),
                work.order().serviceCode(),
                null,
                work.attemptNo(),
                deadline,
                SmsProductMode.valueOf(work.order().productType().name()),
                work.order().receptionKeyword(),
                work.externalProductUid());
    }

    private static SmsOrderFlowResult result(
            ProviderOrderContext order,
            SmsOrderFlowOutcome outcome,
            int messagesProcessed) {
        return new SmsOrderFlowResult(
                order.orderNo(), order.status(), outcome, messagesProcessed);
    }

    private static boolean isTerminal(OrderStatus status) {
        return status == OrderStatus.COMPLETED
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.EXPIRED
                || status == OrderStatus.FAILED
                || status == OrderStatus.REFUNDED;
    }

    private static String requestId(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().replace("-", "");
    }
}
