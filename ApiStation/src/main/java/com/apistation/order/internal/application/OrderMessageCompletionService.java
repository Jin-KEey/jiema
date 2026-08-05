package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.api.OrderMessageCompletion;
import com.apistation.order.api.OrderMessageCompletionCommand;
import com.apistation.order.api.OrderMessageCompletionResult;
import com.apistation.order.internal.domain.OrderMessageCompletionOutcome;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderMessageCompletionService implements OrderMessageCompletion {

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository statusLogRepository;
    private final OrderUserLockRepository userLockRepository;
    private final OrderFunds orderFunds;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderMessageCompletionService(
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

    public OrderMessageCompletionService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository userLockRepository,
            OrderFunds orderFunds) {
        this(orderRepository, statusLogRepository, userLockRepository, orderFunds,
                OperationalMetrics.noop());
    }

    @Override
    @Transactional
    public OrderMessageCompletionResult complete(OrderMessageCompletionCommand command) {
        if (!userLockRepository.lockUser(command.userId())) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        SmsOrder order = orderRepository.findOwnedForUpdate(command.orderNo(), command.userId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
        OrderMessageCompletionOutcome outcome = order.completeFromMessage(
                command.messageReceivedAt(), command.completedAt());
        if (outcome == OrderMessageCompletionOutcome.ALREADY_COMPLETED) {
            return new OrderMessageCompletionResult(order.orderNo(), order.status(), false);
        }
        if (outcome == OrderMessageCompletionOutcome.NOT_READY) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_READY_FOR_MESSAGE);
        }

        orderRepository.save(order);
        statusLogRepository.save(SmsOrderStatusLog.systemMessageReceived(
                order, command.messageReceivedAt()));
        statusLogRepository.save(SmsOrderStatusLog.systemCompleted(
                order, command.completedAt()));
        orderFunds.debit(order.orderNo());
        operationalMetrics.recordOrderTerminal("COMPLETED", "MESSAGE");
        return new OrderMessageCompletionResult(order.orderNo(), order.status(), true);
    }
}
