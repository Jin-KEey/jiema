package com.apistation.provider.internal.application;

import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.order.api.FailProviderOrderCommand;
import com.apistation.order.api.OrderProviderWorkflow;
import com.apistation.order.api.OrderStatus;
import com.apistation.order.api.PrepareProviderOrderCommand;
import com.apistation.order.api.ProviderOrderContext;
import com.apistation.order.api.RecordProviderAllocationCommand;
import com.apistation.provider.api.SmsNumberAllocation;
import com.apistation.provider.internal.domain.AllocatedSmsNumber;
import com.apistation.provider.internal.domain.AllocatedSmsNumberRepository;
import com.apistation.provider.internal.domain.ProviderAttemptStatus;
import com.apistation.provider.internal.domain.ProviderMappingSnapshot;
import com.apistation.provider.internal.domain.ProviderOrderAttempt;
import com.apistation.provider.internal.domain.ProviderOrderAttemptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

@Service
public class ProviderFlowTransaction {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final OrderProviderWorkflow orderWorkflow;
    private final ProviderOrderAttemptRepository attemptRepository;
    private final AllocatedSmsNumberRepository numberRepository;
    private final ProviderProductMappingResolver mappingResolver;

    public ProviderFlowTransaction(
            OrderProviderWorkflow orderWorkflow,
            ProviderOrderAttemptRepository attemptRepository,
            AllocatedSmsNumberRepository numberRepository,
            ProviderProductMappingResolver mappingResolver) {
        this.orderWorkflow = orderWorkflow;
        this.attemptRepository = attemptRepository;
        this.numberRepository = numberRepository;
        this.mappingResolver = mappingResolver;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderFlowWorkItem prepare(String orderNo, Long providerId, String providerCode) {
        LocalDateTime now = now();
        ProviderOrderContext order = orderWorkflow.prepare(
                new PrepareProviderOrderCommand(orderNo, providerId, now));
        if (isTerminal(order.status())) {
            return new ProviderFlowWorkItem(order, null, null, null, null, null, null, null, null);
        }

        ProviderOrderAttempt attempt = attemptRepository
                .findFirstByOrderIdForUpdate(order.orderId())
                .orElse(null);
        if (attempt == null) {
            ProviderMappingSnapshot mapping = mappingResolver.resolveForNewAttempt(
                    providerCode, providerId, order.productSkuId());
            attempt = attemptRepository.save(ProviderOrderAttempt.first(
                        stableId("PFA", order.orderNo()),
                        order.orderId(),
                        providerId,
                        mapping,
                        stableId("REQ", order.orderNo()),
                        now));
        }
        if (!attempt.providerId().equals(providerId)) {
            throw new IllegalStateException("provider attempt does not match order provider");
        }
        attempt.markRequesting(now);
        attemptRepository.save(attempt);

        AllocatedSmsNumber number = numberRepository
                .findByOrderIdForUpdate(order.orderId())
                .orElse(null);
        if ((order.status() == OrderStatus.NUMBER_ALLOCATED
                || order.status() == OrderStatus.WAITING_MESSAGE) && number == null) {
            throw new IllegalStateException("allocated order has no persisted number");
        }
        return workItem(order, attempt, number);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderFlowWorkItem persistAllocation(
            String orderNo,
            Long providerId,
            SmsNumberAllocation allocation,
            ProtectedSensitiveText protectedNumber) {
        LocalDateTime allocatedAt = local(allocation.allocatedAt());
        ProviderOrderContext order = orderWorkflow.recordAllocation(
                new RecordProviderAllocationCommand(
                        orderNo, providerId, allocation.cost(), allocatedAt));
        ProviderOrderAttempt attempt = attemptRepository
                .findFirstByOrderIdForUpdate(order.orderId())
                .orElseThrow(() -> new IllegalStateException("provider attempt is missing"));
        AllocatedSmsNumber number = numberRepository
                .findByOrderIdForUpdate(order.orderId())
                .orElse(null);

        if (isTerminal(order.status())) {
            if (attempt.status() == ProviderAttemptStatus.SUCCESS) {
                attempt.succeed(allocation.externalAllocationId(), allocation.cost(), now());
                if (number == null || !number.matches(
                        providerId, allocation.externalAllocationId(), protectedNumber.keyedHash())) {
                    throw new IllegalStateException("successful provider attempt has no matching number");
                }
                return workItem(order, attempt, number);
            }
            attempt.fail("ORDER_TERMINAL", "订单已终止，忽略分配结果", now());
            attemptRepository.save(attempt);
            return workItem(order, attempt, null);
        }

        attempt.succeed(allocation.externalAllocationId(), allocation.cost(), now());
        attemptRepository.save(attempt);
        if (number == null) {
            number = AllocatedSmsNumber.active(
                    order.orderId(),
                    providerId,
                    attempt.id(),
                    allocation.countryCode(),
                    protectedNumber.ciphertext(),
                    protectedNumber.keyVersion(),
                    mask(allocation.phoneNumber()),
                    protectedNumber.keyedHash(),
                    allocation.externalAllocationId(),
                    allocatedAt,
                    local(allocation.expiresAt()));
            numberRepository.save(number);
        } else if (!number.matches(
                providerId, allocation.externalAllocationId(), protectedNumber.keyedHash())) {
            throw new IllegalStateException("persisted number conflicts with provider allocation");
        }
        return workItem(order, attempt, number);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderOrderContext markPending(
            String orderNo,
            Long providerId,
            String failureCode,
            String failureMessage) {
        LocalDateTime now = now();
        ProviderOrderContext order = orderWorkflow.prepare(
                new PrepareProviderOrderCommand(orderNo, providerId, now));
        ProviderOrderAttempt attempt = attemptRepository
                .findFirstByOrderIdForUpdate(order.orderId())
                .orElseThrow(() -> new IllegalStateException("provider attempt is missing"));
        if (!isTerminal(order.status())) {
            attempt.markPending(failureCode, failureMessage, now);
            attemptRepository.save(attempt);
        }
        return order;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ProviderOrderContext fail(
            String orderNo,
            Long providerId,
            String failureCode,
            String failureMessage) {
        LocalDateTime now = now();
        ProviderOrderContext order = orderWorkflow.fail(new FailProviderOrderCommand(
                orderNo, providerId, failureCode, failureMessage, now));
        ProviderOrderAttempt attempt = attemptRepository
                .findFirstByOrderIdForUpdate(order.orderId())
                .orElse(null);
        if (attempt != null && attempt.status() != com.apistation.provider.internal.domain.ProviderAttemptStatus.SUCCESS) {
            attempt.fail(failureCode, failureMessage, now);
            attemptRepository.save(attempt);
        }
        return order;
    }

    private static boolean isTerminal(OrderStatus status) {
        return status == OrderStatus.COMPLETED
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.EXPIRED
                || status == OrderStatus.FAILED
                || status == OrderStatus.REFUNDED;
    }

    private static ProviderFlowWorkItem workItem(
            ProviderOrderContext order,
            ProviderOrderAttempt attempt,
            AllocatedSmsNumber number) {
        return new ProviderFlowWorkItem(
                order,
                attempt.attemptNo(),
                attempt.requestId(),
                attempt.externalProductCodeSnapshot(),
                attempt.externalProductUidSnapshot(),
                attempt.providerCostSnapshot(),
                attempt.currencySnapshot(),
                number == null ? null : number.externalNumberId(),
                number == null ? null : number.allocatedAt());
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(BUSINESS_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    private static LocalDateTime local(Instant value) {
        return LocalDateTime.ofInstant(value, BUSINESS_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }

    private static String mask(String phoneNumber) {
        int visible = Math.min(4, phoneNumber.length());
        return "*".repeat(phoneNumber.length() - visible)
                + phoneNumber.substring(phoneNumber.length() - visible);
    }

    private static String stableId(String prefix, String orderNo) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(orderNo.getBytes(StandardCharsets.UTF_8));
            return prefix + "-" + HexFormat.of().formatHex(digest).substring(0, 48);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable");
        }
    }
}
