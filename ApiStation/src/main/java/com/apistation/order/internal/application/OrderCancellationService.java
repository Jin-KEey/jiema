package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.CustomerOrderCancelCommand;
import com.apistation.order.api.CustomerOrderCancelResult;
import com.apistation.order.api.CustomerOrderCanceller;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.OrderCancellationOutcome;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;

@Service
public class OrderCancellationService implements CustomerOrderCanceller {

    private static final Logger log = LoggerFactory.getLogger(OrderCancellationService.class);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository statusLogRepository;
    private final OrderUserLockRepository userLockRepository;
    private final OrderFunds orderFunds;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderCancellationService(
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

    public OrderCancellationService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository userLockRepository,
            OrderFunds orderFunds) {
        this(orderRepository, statusLogRepository, userLockRepository, orderFunds,
                OperationalMetrics.noop());
    }

    @Transactional
    public CancelOrderResult cancel(CancelOrderCommand command) {
        try {
            CancellationExecution result = execute(normalize(command));
            return new CancelOrderResult(OrderView.from(result.order()), result.cancelledNow());
        } catch (PessimisticLockingFailureException | ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    @Override
    @Transactional
    public CustomerOrderCancelResult cancel(CustomerOrderCancelCommand command) {
        try {
            CancellationExecution result = execute(normalize(command));
            SmsOrder order = result.order();
            return new CustomerOrderCancelResult(
                    order.orderNo(), order.status(), order.cancelledAt(), result.cancelledNow());
        } catch (PessimisticLockingFailureException | ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    private CancellationExecution execute(NormalizedCancel request) {
        if (!userLockRepository.lockUser(request.userId())) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        SmsOrder order = orderRepository
                .findOwnedForUpdate(request.orderNo(), request.userId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        OrderStatus previousStatus = order.status();
        long expectedVersion = request.expectedVersion() == null
                ? order.version()
                : request.expectedVersion();
        OrderCancellationOutcome outcome = order.cancel(expectedVersion, now);
        if (outcome == OrderCancellationOutcome.ALREADY_CANCELLED) {
            return new CancellationExecution(order, false);
        }
        if (outcome == OrderCancellationOutcome.VERSION_CONFLICT) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        if (outcome == OrderCancellationOutcome.STATUS_NOT_CANCELLABLE) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_CANCELLABLE);
        }

        orderRepository.save(order);
        statusLogRepository.save(SmsOrderStatusLog.userCancelled(
                order,
                previousStatus,
                request.reason(),
                request.userId(),
                request.traceId(),
                now));
        orderFunds.unfreeze(order.orderNo());

        log.info(
                "order_cancelled order_no={} user_id={} previous_status={} status={} version={}",
                order.orderNo(),
                order.userId(),
                previousStatus,
                order.status(),
                order.version());
        operationalMetrics.recordOrderTerminal("CANCELLED", "USER");
        return new CancellationExecution(order, true);
    }

    private static NormalizedCancel normalize(CancelOrderCommand command) {
        if (command == null
                || command.userId() == null || command.userId() <= 0
                || command.expectedVersion() == null || command.expectedVersion() < 0) {
            throw new BusinessException(OrderErrorCode.INVALID_CANCEL_REQUEST);
        }
        return new NormalizedCancel(
                command.userId(),
                normalizeOrderNo(command.orderNo()),
                command.expectedVersion(),
                normalizeRequired(command.reason(), 200),
                normalizeOptional(command.traceId(), 64));
    }

    private static NormalizedCancel normalize(CustomerOrderCancelCommand command) {
        if (command == null || command.userId() == null || command.userId() <= 0) {
            throw new BusinessException(OrderErrorCode.INVALID_CANCEL_REQUEST);
        }
        return new NormalizedCancel(
                command.userId(),
                normalizeOrderNo(command.orderNo()),
                null,
                normalizeRequired(command.reason(), 200),
                normalizeOptional(command.traceId(), 64));
    }

    private static String normalizeOrderNo(String value) {
        return normalizeRequired(value, 64).toUpperCase(Locale.ROOT);
    }

    private static String normalizeRequired(String value, int maxLength) {
        String normalized = normalizeOptional(value, maxLength);
        if (normalized == null) {
            throw new BusinessException(OrderErrorCode.INVALID_CANCEL_REQUEST);
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT)) {
            throw new BusinessException(OrderErrorCode.INVALID_CANCEL_REQUEST);
        }
        return normalized;
    }

    private record NormalizedCancel(
            Long userId,
            String orderNo,
            Long expectedVersion,
            String reason,
            String traceId) {
    }

    private record CancellationExecution(SmsOrder order, boolean cancelledNow) {
    }
}
