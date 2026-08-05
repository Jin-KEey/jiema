package com.apistation.order.internal.application;

import com.apistation.order.api.OrderFunds;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.order.internal.domain.OrderExpirationOutcome;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

@Service
public class OrderTimeoutProcessor {

    private static final Logger log = LoggerFactory.getLogger(OrderTimeoutProcessor.class);

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository statusLogRepository;
    private final OrderUserLockRepository userLockRepository;
    private final OrderFunds orderFunds;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderTimeoutProcessor(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository userLockRepository,
            OrderFunds orderFunds,
            OperationalMetrics operationalMetrics) {
        this.orderRepository = orderRepository;
        this.statusLogRepository = statusLogRepository;
        this.userLockRepository = userLockRepository;
        this.orderFunds = orderFunds;
        this.operationalMetrics = operationalMetrics;
    }

    public OrderTimeoutProcessor(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository userLockRepository,
            OrderFunds orderFunds) {
        this(orderRepository, statusLogRepository, userLockRepository, orderFunds,
                OperationalMetrics.noop());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OrderTimeoutProcessResult expire(
            ExpiredOrderCandidate candidate,
            LocalDateTime expiredAt) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(expiredAt, "expiredAt must not be null");

        if (!userLockRepository.lockUser(candidate.userId())) {
            return OrderTimeoutProcessResult.SKIPPED;
        }
        SmsOrder order = orderRepository.findByIdForUpdate(candidate.orderId()).orElse(null);
        if (order == null
                || !order.userId().equals(candidate.userId())
                || !order.orderNo().equals(candidate.orderNo())) {
            return OrderTimeoutProcessResult.SKIPPED;
        }
        OrderStatus previousStatus = order.status();
        if (order.expire(expiredAt) == OrderExpirationOutcome.NOT_ELIGIBLE) {
            return OrderTimeoutProcessResult.SKIPPED;
        }

        orderRepository.save(order);
        statusLogRepository.save(SmsOrderStatusLog.systemExpired(order, previousStatus, expiredAt));
        orderFunds.unfreeze(order.orderNo());

        log.info(
                "order_expired order_no={} user_id={} previous_status={} status={} version={}",
                order.orderNo(),
                order.userId(),
                previousStatus,
                order.status(),
                order.version());
        operationalMetrics.recordOrderTerminal("EXPIRED", "TIMEOUT");
        return OrderTimeoutProcessResult.EXPIRED;
    }
}
