package com.apistation.order.internal.domain;

import com.apistation.order.api.OrderStatus;
import com.apistation.product.api.ProductType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "sms_order")
public class SmsOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_no", nullable = false, length = 64, unique = true, updatable = false)
    private String orderNo;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(name = "product_sku_id", nullable = false, updatable = false)
    private Long productSkuId;

    @Column(name = "country_code_snapshot", nullable = false, length = 8, updatable = false)
    private String countryCodeSnapshot;

    @Column(name = "service_code_snapshot", nullable = false, length = 64, updatable = false)
    private String serviceCodeSnapshot;

    @Column(name = "sku_name_snapshot", nullable = false, length = 255, updatable = false)
    private String skuNameSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_type_snapshot", nullable = false, length = 32, updatable = false)
    private ProductType productTypeSnapshot;

    @Column(name = "reception_keyword", length = 128, updatable = false)
    private String receptionKeyword;

    @Column(name = "sale_price", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal salePrice;

    @Column(name = "provider_cost", precision = 19, scale = 4)
    private BigDecimal providerCost;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private OrderStatus status;

    @Column(name = "idempotency_key", nullable = false, length = 128, updatable = false)
    private String idempotencyKey;

    @Column(name = "current_provider_id")
    private Long currentProviderId;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_message", length = 512)
    private String failureMessage;

    @Column(name = "client_ip", length = 64, updatable = false)
    private String clientIp;

    @Column(name = "allocated_at")
    private LocalDateTime allocatedAt;

    @Column(name = "message_received_at")
    private LocalDateTime messageReceivedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "expires_at")
    private LocalDateTime expiresAt;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    protected SmsOrder() {
    }

    private SmsOrder(
            String orderNo,
            Long userId,
            Long productSkuId,
            String countryCodeSnapshot,
            String serviceCodeSnapshot,
            String skuNameSnapshot,
            ProductType productTypeSnapshot,
            String receptionKeyword,
            BigDecimal salePrice,
            String currency,
            String idempotencyKey,
            String clientIp,
            LocalDateTime createdAt,
            LocalDateTime expiresAt) {
        this.orderNo = requireText(orderNo, 64, "orderNo");
        this.userId = requirePositive(userId, "userId");
        this.productSkuId = requirePositive(productSkuId, "productSkuId");
        this.countryCodeSnapshot = requireText(countryCodeSnapshot, 8, "countryCodeSnapshot");
        this.serviceCodeSnapshot = requireText(serviceCodeSnapshot, 64, "serviceCodeSnapshot");
        this.skuNameSnapshot = requireText(skuNameSnapshot, 255, "skuNameSnapshot");
        this.productTypeSnapshot = Objects.requireNonNull(
                productTypeSnapshot, "productTypeSnapshot must not be null");
        this.receptionKeyword = normalizeReceptionKeyword(productTypeSnapshot, receptionKeyword);
        this.salePrice = normalizeMoney(salePrice, "salePrice");
        this.currency = requireCurrency(currency);
        this.status = OrderStatus.CREATED;
        this.idempotencyKey = requireText(idempotencyKey, 128, "idempotencyKey");
        this.clientIp = optionalText(clientIp, 64, "clientIp");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = createdAt;
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!this.expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
    }

    public static SmsOrder create(
            String orderNo,
            Long userId,
            Long productSkuId,
            String countryCodeSnapshot,
            String serviceCodeSnapshot,
            String skuNameSnapshot,
            ProductType productTypeSnapshot,
            String receptionKeyword,
            BigDecimal salePrice,
            String currency,
            String idempotencyKey,
            String clientIp,
            LocalDateTime createdAt,
            LocalDateTime expiresAt) {
        return new SmsOrder(
                orderNo, userId, productSkuId, countryCodeSnapshot, serviceCodeSnapshot,
                skuNameSnapshot, productTypeSnapshot, receptionKeyword, salePrice, currency,
                idempotencyKey, clientIp, createdAt, expiresAt);
    }

    public static SmsOrder create(
            String orderNo, Long userId, Long productSkuId, String countryCodeSnapshot,
            String serviceCodeSnapshot, String skuNameSnapshot, BigDecimal salePrice,
            String currency, String idempotencyKey, String clientIp,
            LocalDateTime createdAt, LocalDateTime expiresAt) {
        return create(orderNo, userId, productSkuId, countryCodeSnapshot,
                serviceCodeSnapshot, skuNameSnapshot, ProductType.VERIFICATION_CODE, null,
                salePrice, currency, idempotencyKey, clientIp, createdAt, expiresAt);
    }

    public boolean matchesCreateRequest(Long requestedSkuId) {
        return Objects.equals(productSkuId, requestedSkuId);
    }

    public boolean matchesCreateRequest(Long requestedSkuId, String requestedReceptionKeyword) {
        return Objects.equals(productSkuId, requestedSkuId)
                && Objects.equals(receptionKeyword, normalizeOptionalKeyword(requestedReceptionKeyword));
    }

    public OrderCancellationOutcome cancel(long expectedVersion, LocalDateTime cancelledAt) {
        Objects.requireNonNull(cancelledAt, "cancelledAt must not be null");
        if (status == OrderStatus.CANCELLED) {
            return OrderCancellationOutcome.ALREADY_CANCELLED;
        }
        if (version != expectedVersion) {
            return OrderCancellationOutcome.VERSION_CONFLICT;
        }
        if (!canReleaseReservedFunds(status)) {
            return OrderCancellationOutcome.STATUS_NOT_CANCELLABLE;
        }
        status = OrderStatus.CANCELLED;
        this.cancelledAt = cancelledAt;
        return OrderCancellationOutcome.CANCELLED;
    }

    public OrderExpirationOutcome expire(LocalDateTime expiredAt) {
        Objects.requireNonNull(expiredAt, "expiredAt must not be null");
        if (!canReleaseReservedFunds(status)
                || expiresAt == null
                || expiresAt.isAfter(expiredAt)) {
            return OrderExpirationOutcome.NOT_ELIGIBLE;
        }
        status = OrderStatus.EXPIRED;
        return OrderExpirationOutcome.EXPIRED;
    }

    public boolean beginAllocation(Long providerId) {
        Long requiredProviderId = requirePositive(providerId, "providerId");
        if (status == OrderStatus.CREATED) {
            status = OrderStatus.ALLOCATING;
            currentProviderId = requiredProviderId;
            failureCode = null;
            failureMessage = null;
            return true;
        }
        if (status == OrderStatus.ALLOCATING && Objects.equals(currentProviderId, requiredProviderId)) {
            return false;
        }
        throw new IllegalStateException("order is not ready for provider allocation");
    }

    public boolean recordNumberAllocation(
            Long providerId,
            BigDecimal providerCost,
            LocalDateTime allocatedAt) {
        Long requiredProviderId = requirePositive(providerId, "providerId");
        BigDecimal normalizedCost = normalizeMoney(providerCost, "providerCost");
        Objects.requireNonNull(allocatedAt, "allocatedAt must not be null");
        if (status == OrderStatus.ALLOCATING) {
            if (!Objects.equals(currentProviderId, requiredProviderId)) {
                throw new IllegalStateException("provider allocation does not match current provider");
            }
            status = OrderStatus.NUMBER_ALLOCATED;
            this.providerCost = normalizedCost;
            this.allocatedAt = allocatedAt;
            return true;
        }
        if ((status == OrderStatus.NUMBER_ALLOCATED || status == OrderStatus.WAITING_MESSAGE)
                && Objects.equals(currentProviderId, requiredProviderId)
                && Objects.equals(this.providerCost, normalizedCost)
                && Objects.equals(this.allocatedAt, allocatedAt)) {
            return false;
        }
        throw new IllegalStateException("order is not allocating a number");
    }

    public boolean beginWaitingMessage() {
        if (status == OrderStatus.NUMBER_ALLOCATED) {
            status = OrderStatus.WAITING_MESSAGE;
            return true;
        }
        if (status == OrderStatus.WAITING_MESSAGE) {
            return false;
        }
        throw new IllegalStateException("order has no allocated number");
    }

    public boolean failProviderAllocation(
            Long providerId,
            String failureCode,
            String failureMessage) {
        Long requiredProviderId = requirePositive(providerId, "providerId");
        if (status == OrderStatus.FAILED) {
            return false;
        }
        if (!canReleaseReservedFunds(status)
                || (currentProviderId != null && !Objects.equals(currentProviderId, requiredProviderId))) {
            throw new IllegalStateException("order is not eligible for provider failure");
        }
        currentProviderId = requiredProviderId;
        this.failureCode = requireText(failureCode, 64, "failureCode");
        this.failureMessage = optionalText(failureMessage, 512, "failureMessage");
        status = OrderStatus.FAILED;
        return true;
    }

    public OrderMessageCompletionOutcome completeFromMessage(
            LocalDateTime messageReceivedAt,
            LocalDateTime completedAt) {
        Objects.requireNonNull(messageReceivedAt, "messageReceivedAt must not be null");
        Objects.requireNonNull(completedAt, "completedAt must not be null");
        if (completedAt.isBefore(messageReceivedAt)) {
            throw new IllegalArgumentException("completedAt must not be before messageReceivedAt");
        }
        if (status == OrderStatus.COMPLETED) {
            return OrderMessageCompletionOutcome.ALREADY_COMPLETED;
        }
        if (status != OrderStatus.WAITING_MESSAGE) {
            return OrderMessageCompletionOutcome.NOT_READY;
        }
        status = OrderStatus.COMPLETED;
        this.messageReceivedAt = messageReceivedAt;
        this.completedAt = completedAt;
        return OrderMessageCompletionOutcome.COMPLETED;
    }

    @PrePersist
    void onCreate() {
        validateState();
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = createdAt;
        }
    }

    @PreUpdate
    void onUpdate() {
        validateState();
        updatedAt = LocalDateTime.now();
    }

    public Long id() { return id; }
    public String orderNo() { return orderNo; }
    public Long userId() { return userId; }
    public Long productSkuId() { return productSkuId; }
    public String countryCodeSnapshot() { return countryCodeSnapshot; }
    public String serviceCodeSnapshot() { return serviceCodeSnapshot; }
    public String skuNameSnapshot() { return skuNameSnapshot; }
    public ProductType productTypeSnapshot() { return productTypeSnapshot; }
    public String receptionKeyword() { return receptionKeyword; }
    public BigDecimal salePrice() { return salePrice; }
    public BigDecimal providerCost() { return providerCost; }
    public String currency() { return currency; }
    public OrderStatus status() { return status; }
    public String idempotencyKey() { return idempotencyKey; }
    public Long currentProviderId() { return currentProviderId; }
    public String failureCode() { return failureCode; }
    public String failureMessage() { return failureMessage; }
    public String clientIp() { return clientIp; }
    public LocalDateTime allocatedAt() { return allocatedAt; }
    public LocalDateTime messageReceivedAt() { return messageReceivedAt; }
    public LocalDateTime completedAt() { return completedAt; }
    public LocalDateTime cancelledAt() { return cancelledAt; }
    public LocalDateTime expiresAt() { return expiresAt; }
    public long version() { return version; }
    public LocalDateTime createdAt() { return createdAt; }
    public LocalDateTime updatedAt() { return updatedAt; }

    private void validateState() {
        if (status == null) {
            throw new IllegalStateException("order status must not be null");
        }
        if (expiresAt != null && !expiresAt.isAfter(createdAt)) {
            throw new IllegalStateException("expiresAt must be after createdAt");
        }
    }

    private static boolean canReleaseReservedFunds(OrderStatus status) {
        return status == OrderStatus.CREATED
                || status == OrderStatus.ALLOCATING
                || status == OrderStatus.NUMBER_ALLOCATED
                || status == OrderStatus.WAITING_MESSAGE;
    }

    private static BigDecimal normalizeMoney(BigDecimal value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        try {
            BigDecimal normalized = value.setScale(4, RoundingMode.UNNECESSARY);
            if (normalized.signum() < 0 || normalized.precision() - normalized.scale() > 15) {
                throw new IllegalArgumentException(field + " is outside DECIMAL(19,4)");
            }
            return normalized;
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(field + " supports at most four decimal places", exception);
        }
    }

    private static Long requirePositive(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " must be positive");
        }
        return value;
    }

    private static String requireCurrency(String value) {
        String normalized = requireText(value, 3, "currency");
        if (!normalized.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("currency must contain three uppercase letters");
        }
        return normalized;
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

    private static String normalizeReceptionKeyword(ProductType productType, String value) {
        String normalized = normalizeOptionalKeyword(value);
        if (productType == ProductType.GENERAL_SMS && normalized == null) {
            throw new IllegalArgumentException("receptionKeyword is required for general SMS");
        }
        if (productType == ProductType.VERIFICATION_CODE && normalized != null) {
            throw new IllegalArgumentException("receptionKeyword is not supported for verification products");
        }
        return normalized;
    }

    private static String normalizeOptionalKeyword(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > 128 || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException("receptionKeyword is invalid");
        }
        return normalized;
    }
}
