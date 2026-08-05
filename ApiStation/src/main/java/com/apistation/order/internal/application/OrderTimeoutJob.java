package com.apistation.order.internal.application;

import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.internal.domain.OrderTimeoutCursor;
import com.apistation.order.internal.domain.SmsOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
public class OrderTimeoutJob {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutJob.class);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_BATCH_SIZE = 500;
    private static final int MAX_PER_RUN = 10_000;

    private final SmsOrderRepository orderRepository;
    private final OrderTimeoutProcessor processor;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderTimeoutJob(
            SmsOrderRepository orderRepository,
            OrderTimeoutProcessor processor,
            OperationalMetrics operationalMetrics) {
        this.orderRepository = orderRepository;
        this.processor = processor;
        this.operationalMetrics = operationalMetrics;
    }

    public OrderTimeoutJob(
            SmsOrderRepository orderRepository,
            OrderTimeoutProcessor processor) {
        this(orderRepository, processor, OperationalMetrics.noop());
    }

    public OrderTimeoutRunResult runOnce(int batchSize, int maxPerRun) {
        validateLimits(batchSize, maxPerRun);
        try {
            return executeRun(batchSize, maxPerRun);
        } catch (RuntimeException exception) {
            operationalMetrics.recordJobItems("ORDER_TIMEOUT", "ERROR", 1);
            throw exception;
        }
    }

    private OrderTimeoutRunResult executeRun(int batchSize, int maxPerRun) {
        LocalDateTime deadline = LocalDateTime.now(BUSINESS_ZONE);
        OrderTimeoutCursor cursor = null;
        int scanned = 0;
        int expired = 0;
        int skipped = 0;
        int failed = 0;

        while (scanned < maxPerRun) {
            int limit = Math.min(batchSize, maxPerRun - scanned);
            List<ExpiredOrderCandidate> candidates = orderRepository
                    .findExpiredActiveCandidates(deadline, cursor, limit);
            if (candidates.isEmpty()) {
                break;
            }
            for (ExpiredOrderCandidate candidate : candidates) {
                cursor = candidate.cursor();
                scanned++;
                try {
                    if (processor.expire(candidate, deadline) == OrderTimeoutProcessResult.EXPIRED) {
                        expired++;
                    } else {
                        skipped++;
                    }
                } catch (RuntimeException exception) {
                    failed++;
                    log.warn(
                            "order_timeout_failed order_no={} error_type={}",
                            candidate.orderNo(),
                            exception.getClass().getSimpleName());
                }
            }
            if (candidates.size() < limit) {
                break;
            }
        }

        OrderTimeoutRunResult result = new OrderTimeoutRunResult(scanned, expired, skipped, failed);
        operationalMetrics.recordJobItems("ORDER_TIMEOUT", "EXPIRED", result.expired());
        operationalMetrics.recordJobItems("ORDER_TIMEOUT", "SKIPPED", result.skipped());
        operationalMetrics.recordJobItems("ORDER_TIMEOUT", "FAILED", result.failed());
        log.info(
                "order_timeout_run_completed scanned={} expired={} skipped={} failed={}",
                result.scanned(), result.expired(), result.skipped(), result.failed());
        return result;
    }

    private static void validateLimits(int batchSize, int maxPerRun) {
        if (batchSize <= 0 || batchSize > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("batchSize must be between 1 and 500");
        }
        if (maxPerRun <= 0 || maxPerRun > MAX_PER_RUN) {
            throw new IllegalArgumentException("maxPerRun must be between 1 and 10000");
        }
    }
}
