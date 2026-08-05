package com.apistation.order.internal.domain;

import com.apistation.order.api.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sms_order_status_log")
public class SmsOrderStatusLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private Long orderId;

    @Column(name = "order_no", nullable = false, length = 64, updatable = false)
    private String orderNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 32, updatable = false)
    private OrderStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 32, updatable = false)
    private OrderStatus toStatus;

    @Column(name = "reason_code", length = 64, updatable = false)
    private String reasonCode;

    @Column(name = "reason_message", length = 512, updatable = false)
    private String reasonMessage;

    @Enumerated(EnumType.STRING)
    @Column(name = "operator_type", nullable = false, length = 32, updatable = false)
    private OrderOperatorType operatorType;

    @Column(name = "operator_id", updatable = false)
    private Long operatorId;

    @Column(name = "trace_id", length = 64, updatable = false)
    private String traceId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected SmsOrderStatusLog() {
    }

    private SmsOrderStatusLog(
            Long orderId,
            String orderNo,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            String reasonCode,
            String reasonMessage,
            OrderOperatorType operatorType,
            Long operatorId,
            String traceId,
            LocalDateTime createdAt) {
        this.orderId = requirePositive(orderId, "orderId");
        this.orderNo = requireText(orderNo, 64, "orderNo");
        this.fromStatus = fromStatus;
        this.toStatus = Objects.requireNonNull(toStatus, "toStatus must not be null");
        if (fromStatus == toStatus) {
            throw new IllegalArgumentException("status transition must change the status");
        }
        this.reasonCode = optionalText(reasonCode, 64, "reasonCode");
        this.reasonMessage = optionalText(reasonMessage, 512, "reasonMessage");
        this.operatorType = Objects.requireNonNull(operatorType, "operatorType must not be null");
        this.operatorId = operatorId == null ? null : requirePositive(operatorId, "operatorId");
        this.traceId = optionalText(traceId, 64, "traceId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static SmsOrderStatusLog orderCreated(
            SmsOrder order,
            Long operatorId,
            String traceId,
            LocalDateTime createdAt) {
        Objects.requireNonNull(order, "order must not be null");
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), null, OrderStatus.CREATED,
                "ORDER_CREATED", "用户创建订单", OrderOperatorType.USER,
                operatorId, traceId, createdAt);
    }

    public static SmsOrderStatusLog userCancelled(
            SmsOrder order,
            OrderStatus previousStatus,
            String reason,
            Long operatorId,
            String traceId,
            LocalDateTime createdAt) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.status() != OrderStatus.CANCELLED) {
            throw new IllegalArgumentException("order must be cancelled");
        }
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), previousStatus, OrderStatus.CANCELLED,
                "USER_CANCELLED", reason, OrderOperatorType.USER,
                operatorId, traceId, createdAt);
    }

    public static SmsOrderStatusLog systemExpired(
            SmsOrder order,
            OrderStatus previousStatus,
            LocalDateTime createdAt) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.status() != OrderStatus.EXPIRED) {
            throw new IllegalArgumentException("order must be expired");
        }
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), previousStatus, OrderStatus.EXPIRED,
                "ORDER_EXPIRED", "订单超过有效期", OrderOperatorType.SYSTEM,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog providerAllocationStarted(
            SmsOrder order,
            LocalDateTime createdAt) {
        requireStatus(order, OrderStatus.ALLOCATING);
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), OrderStatus.CREATED, OrderStatus.ALLOCATING,
                "PROVIDER_ALLOCATION_STARTED", "开始申请号码", OrderOperatorType.PROVIDER,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog providerNumberAllocated(
            SmsOrder order,
            LocalDateTime createdAt) {
        requireStatus(order, OrderStatus.NUMBER_ALLOCATED);
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), OrderStatus.ALLOCATING, OrderStatus.NUMBER_ALLOCATED,
                "PROVIDER_NUMBER_ALLOCATED", "供应商已分配号码", OrderOperatorType.PROVIDER,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog systemWaitingMessage(
            SmsOrder order,
            LocalDateTime createdAt) {
        requireStatus(order, OrderStatus.WAITING_MESSAGE);
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), OrderStatus.NUMBER_ALLOCATED, OrderStatus.WAITING_MESSAGE,
                "WAITING_FOR_MESSAGE", "等待短信", OrderOperatorType.SYSTEM,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog providerAllocationFailed(
            SmsOrder order,
            OrderStatus previousStatus,
            String failureCode,
            String failureMessage,
            LocalDateTime createdAt) {
        requireStatus(order, OrderStatus.FAILED);
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), previousStatus, OrderStatus.FAILED,
                failureCode, failureMessage, OrderOperatorType.PROVIDER,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog systemMessageReceived(
            SmsOrder order,
            LocalDateTime createdAt) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.status() != OrderStatus.COMPLETED) {
            throw new IllegalArgumentException("order must be completed");
        }
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), OrderStatus.WAITING_MESSAGE, OrderStatus.MESSAGE_RECEIVED,
                "MESSAGE_RECEIVED", "收到短信", OrderOperatorType.SYSTEM,
                null, null, createdAt);
    }

    public static SmsOrderStatusLog systemCompleted(
            SmsOrder order,
            LocalDateTime createdAt) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.status() != OrderStatus.COMPLETED) {
            throw new IllegalArgumentException("order must be completed");
        }
        return new SmsOrderStatusLog(
                order.id(), order.orderNo(), OrderStatus.MESSAGE_RECEIVED, OrderStatus.COMPLETED,
                "ORDER_COMPLETED", "订单已完成", OrderOperatorType.SYSTEM,
                null, null, createdAt);
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = LocalDateTime.now();
        }
    }

    public Long id() { return id; }
    public Long orderId() { return orderId; }
    public String orderNo() { return orderNo; }
    public OrderStatus fromStatus() { return fromStatus; }
    public OrderStatus toStatus() { return toStatus; }
    public String reasonCode() { return reasonCode; }
    public String reasonMessage() { return reasonMessage; }
    public OrderOperatorType operatorType() { return operatorType; }
    public Long operatorId() { return operatorId; }
    public String traceId() { return traceId; }
    public LocalDateTime createdAt() { return createdAt; }

    private static void requireStatus(SmsOrder order, OrderStatus expected) {
        Objects.requireNonNull(order, "order must not be null");
        if (order.status() != expected) {
            throw new IllegalArgumentException("order status must be " + expected);
        }
    }

    private static Long requirePositive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String requireText(String value, int maxLength, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " has invalid length");
        }
        return normalized;
    }

    private static String optionalText(String value, int maxLength, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " has invalid length");
        }
        return normalized;
    }
}
