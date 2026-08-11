package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.FailProviderOrderCommand;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderProviderWorkflow;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.api.PrepareProviderOrderCommand;
import com.apistation.order.api.ProviderOrderContext;
import com.apistation.order.api.RecordProviderAllocationCommand;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.OrderLockCandidate;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
public class OrderProviderWorkflowService implements OrderProviderWorkflow {

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository statusLogRepository;
    private final OrderUserLockRepository userLockRepository;
    private final OrderFunds orderFunds;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderProviderWorkflowService(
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

    public OrderProviderWorkflowService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository userLockRepository,
            OrderFunds orderFunds) {
        this(orderRepository, statusLogRepository, userLockRepository, orderFunds,
                OperationalMetrics.noop());
    }

    @Override
    @Transactional
    public ProviderOrderContext prepare(PrepareProviderOrderCommand command) {
        if (command == null) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        String orderNo = requireOrderNo(command.orderNo());
        Long providerId = requireProviderId(command.providerId());
        LocalDateTime preparedAt = requireTime(command.preparedAt());
        SmsOrder order = lockOrder(orderNo);
        if (isTerminal(order.status())) {
            return context(order, false);
        }
        if (order.status() == OrderStatus.NUMBER_ALLOCATED
                || order.status() == OrderStatus.WAITING_MESSAGE) {
            requireCurrentProvider(order, providerId);
            return context(order, false);
        }
        try {
            boolean changed = order.beginAllocation(providerId);
            if (changed) {
                orderRepository.save(order);
                statusLogRepository.save(SmsOrderStatusLog.providerAllocationStarted(order, preparedAt));
            }
            return context(order, changed);
        } catch (IllegalStateException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    @Override
    @Transactional
    public ProviderOrderContext recordAllocation(RecordProviderAllocationCommand command) {
        if (command == null) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        String orderNo = requireOrderNo(command.orderNo());
        Long providerId = requireProviderId(command.providerId());
        BigDecimal providerCost = command.providerCost();
        LocalDateTime allocatedAt = requireTime(command.allocatedAt());
        SmsOrder order = lockOrder(orderNo);
        if (isTerminal(order.status())) {
            return context(order, false);
        }
        try {
            boolean allocated = order.recordNumberAllocation(providerId, providerCost, allocatedAt);
            if (allocated) {
                orderRepository.save(order);
                statusLogRepository.save(SmsOrderStatusLog.providerNumberAllocated(order, allocatedAt));
            }
            boolean waiting = order.beginWaitingMessage();
            if (waiting) {
                orderRepository.save(order);
                statusLogRepository.save(SmsOrderStatusLog.systemWaitingMessage(order, allocatedAt));
            }
            return context(order, allocated || waiting);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    @Override
    @Transactional
    public ProviderOrderContext fail(FailProviderOrderCommand command) {
        if (command == null) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        String orderNo = requireOrderNo(command.orderNo());
        Long providerId = requireProviderId(command.providerId());
        String failureCode = requireText(command.failureCode(), 64);
        String failureMessage = optionalText(command.failureMessage(), 512);
        LocalDateTime failedAt = requireTime(command.failedAt());
        SmsOrder order = lockOrder(orderNo);
        if (isTerminal(order.status())) {
            return context(order, false);
        }
        OrderStatus previousStatus = order.status();
        try {
            boolean changed = order.failProviderAllocation(providerId, failureCode, failureMessage);
            if (changed) {
                orderRepository.save(order);
                statusLogRepository.save(SmsOrderStatusLog.providerAllocationFailed(
                        order, previousStatus, failureCode, failureMessage, failedAt));
                orderFunds.unfreeze(order.orderNo());
                operationalMetrics.recordOrderTerminal("FAILED", "PROVIDER");
            }
            return context(order, changed);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    private SmsOrder lockOrder(String orderNo) {
        OrderLockCandidate candidate = orderRepository.findLockCandidateByOrderNo(orderNo)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        if (!userLockRepository.lockUser(candidate.userId())) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        SmsOrder locked = orderRepository.findByIdForUpdate(candidate.orderId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        if (!locked.orderNo().equals(candidate.orderNo())
                || !locked.userId().equals(candidate.userId())) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        return locked;
    }

    private static ProviderOrderContext context(SmsOrder order, boolean stateChanged) {
        return new ProviderOrderContext(
                order.id(),
                order.userId(),
                order.orderNo(),
                order.productSkuId(),
                order.countryCodeSnapshot(),
                order.serviceCodeSnapshot(),
                order.status(),
                order.currentProviderId(),
                order.expiresAt(),
                stateChanged,
                order.productTypeSnapshot(),
                order.receptionKeyword());
    }

    private static void requireCurrentProvider(SmsOrder order, Long providerId) {
        if (!providerId.equals(order.currentProviderId())) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    private static boolean isTerminal(OrderStatus status) {
        return status == OrderStatus.COMPLETED
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.EXPIRED
                || status == OrderStatus.FAILED
                || status == OrderStatus.REFUNDED;
    }

    private static String requireOrderNo(String value) {
        return requireText(value, 64).toUpperCase(Locale.ROOT);
    }

    private static Long requireProviderId(Long value) {
        if (value == null || value <= 0) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        return value;
    }

    private static LocalDateTime requireTime(LocalDateTime value) {
        if (value == null) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        return value.truncatedTo(ChronoUnit.MILLIS);
    }

    private static String requireText(String value, int maxLength) {
        String normalized = optionalText(value, maxLength);
        if (normalized == null) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        return normalized;
    }

    private static String optionalText(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT)) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
        return normalized;
    }
}
