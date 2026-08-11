package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.CustomerOrderCreateCommand;
import com.apistation.order.api.CustomerOrderCreateResult;
import com.apistation.order.api.CustomerOrderCreator;
import com.apistation.order.api.CustomerOrderView;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.internal.domain.OrderUserLockRepository;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import com.apistation.product.api.ProductSkuIdentity;
import com.apistation.product.api.ProductSkuIdentityReader;
import com.apistation.product.api.SellableProductCatalog;
import com.apistation.product.api.SellableProductSnapshot;
import com.apistation.product.api.ProductType;
import com.apistation.wallet.api.WalletBalanceReader;
import com.apistation.wallet.api.WalletBalanceSnapshot;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.api.WalletTransactionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class OrderCreationService implements CustomerOrderCreator {

    private static final Logger log = LoggerFactory.getLogger(OrderCreationService.class);
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern PUBLIC_SKU_CODE = Pattern.compile(
            "[A-Z0-9][A-Z0-9_-]{1,95}");

    private final SmsOrderRepository orderRepository;
    private final SmsOrderStatusLogRepository statusLogRepository;
    private final OrderUserLockRepository lockRepository;
    private final ProductSkuIdentityReader productSkuIdentityReader;
    private final SellableProductCatalog productCatalog;
    private final WalletBalanceReader walletBalanceReader;
    private final WalletLedger walletLedger;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderCreationService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository lockRepository,
            ProductSkuIdentityReader productSkuIdentityReader,
            SellableProductCatalog productCatalog,
            WalletBalanceReader walletBalanceReader,
            WalletLedger walletLedger,
            OperationalMetrics operationalMetrics) {
        this.orderRepository = orderRepository;
        this.statusLogRepository = statusLogRepository;
        this.lockRepository = lockRepository;
        this.productSkuIdentityReader = productSkuIdentityReader;
        this.productCatalog = productCatalog;
        this.walletBalanceReader = walletBalanceReader;
        this.walletLedger = walletLedger;
        this.operationalMetrics = operationalMetrics;
    }

    public OrderCreationService(
            SmsOrderRepository orderRepository,
            SmsOrderStatusLogRepository statusLogRepository,
            OrderUserLockRepository lockRepository,
            ProductSkuIdentityReader productSkuIdentityReader,
            SellableProductCatalog productCatalog,
            WalletBalanceReader walletBalanceReader,
            WalletLedger walletLedger) {
        this(orderRepository, statusLogRepository, lockRepository, productSkuIdentityReader,
                productCatalog, walletBalanceReader, walletLedger, OperationalMetrics.noop());
    }

    @Transactional
    public CreateOrderResult create(CreateOrderCommand command) {
        long startedAt = System.nanoTime();
        try {
            NormalizedCreate request = normalize(command);
            lockUser(request.userId());
            CreateOrderResult result = createAfterUserLock(request);
            recordCreation("WEBSITE", result.created() ? "CREATED" : "REPLAYED", "NONE", startedAt);
            return result;
        } catch (BusinessException exception) {
            recordCreation("WEBSITE", "FAILED", exception.errorCode().code(), startedAt);
            throw exception;
        } catch (RuntimeException exception) {
            recordCreation("WEBSITE", "FAILED", "INTERNAL_ERROR", startedAt);
            throw exception;
        }
    }

    @Override
    @Transactional
    public CustomerOrderCreateResult create(CustomerOrderCreateCommand command) {
        long startedAt = System.nanoTime();
        try {
            NormalizedCustomerCreate customerRequest = normalize(command);
            lockUser(customerRequest.userId());
            ProductSkuIdentity product = productSkuIdentityReader
                    .findByCode(customerRequest.skuCode())
                    .orElseThrow(() -> new BusinessException(OrderErrorCode.PRODUCT_UNAVAILABLE));
            CreateOrderResult result = createAfterUserLock(new NormalizedCreate(
                    customerRequest.userId(),
                    product.skuId(),
                    customerRequest.idempotencyKey(),
                    customerRequest.clientIp(),
                    customerRequest.traceId(),
                    customerRequest.receptionKeyword()));
            recordCreation("OPENAPI", result.created() ? "CREATED" : "REPLAYED", "NONE", startedAt);
            return new CustomerOrderCreateResult(
                    toCustomerOrderView(result.order(), product.skuCode()),
                    result.created());
        } catch (BusinessException exception) {
            recordCreation("OPENAPI", "FAILED", exception.errorCode().code(), startedAt);
            throw exception;
        } catch (RuntimeException exception) {
            recordCreation("OPENAPI", "FAILED", "INTERNAL_ERROR", startedAt);
            throw exception;
        }
    }

    private void recordCreation(
            String channel, String outcome, String reason, long startedAt) {
        operationalMetrics.recordOrderCreation(
                channel, outcome, reason, Duration.ofNanos(System.nanoTime() - startedAt));
    }

    private void lockUser(Long userId) {
        if (!lockRepository.lockUser(userId)) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }
    }

    private CreateOrderResult createAfterUserLock(NormalizedCreate request) {
        SmsOrder existing = orderRepository
                .findByUserIdAndIdempotencyKey(request.userId(), request.idempotencyKey())
                .orElse(null);
        if (existing != null) {
            return replay(existing, request.skuId(), request.receptionKeyword());
        }

        SellableProductSnapshot product = productCatalog.findSellableById(request.skuId())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.PRODUCT_UNAVAILABLE));
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        String receptionKeyword = validateReceptionKeyword(
                product.productType(), request.receptionKeyword());
        enforceDailyLimit(request.userId(), product, now.toLocalDate());
        enforceWalletBalance(request.userId(), product);

        SmsOrder order = SmsOrder.create(
                nextOrderNo(),
                request.userId(),
                product.skuId(),
                product.countryCode(),
                product.serviceCode(),
                product.serviceName(),
                product.productType(),
                receptionKeyword,
                product.salePrice(),
                product.currency(),
                request.idempotencyKey(),
                request.clientIp(),
                now,
                now.plusSeconds(product.validitySeconds()));
        try {
            orderRepository.save(order);
            statusLogRepository.save(SmsOrderStatusLog.orderCreated(
                    order, request.userId(), request.traceId(), now));
            reserveFunds(order);
        } catch (DataIntegrityViolationException | ObjectOptimisticLockingFailureException exception) {
            throw new BusinessException(OrderErrorCode.STATE_CONFLICT);
        }

        log.info(
                "order_created order_no={} user_id={} sku_id={} amount={} currency={} status={}",
                order.orderNo(),
                order.userId(),
                order.productSkuId(),
                order.salePrice(),
                order.currency(),
                order.status());
        return new CreateOrderResult(OrderItem.from(order), true);
    }

    private static CustomerOrderView toCustomerOrderView(OrderItem order, String skuCode) {
        return new CustomerOrderView(
                order.orderNo(),
                skuCode,
                order.countryCode(),
                order.serviceCode(),
                order.skuName(),
                order.salePrice(),
                order.currency(),
                order.status(),
                order.expiresAt(),
                order.createdAt());
    }

    private void enforceDailyLimit(
            Long userId,
            SellableProductSnapshot product,
            LocalDate businessDate) {
        Integer limit = product.dailyLimitPerUser();
        if (limit == null) {
            return;
        }
        LocalDateTime from = businessDate.atStartOfDay();
        LocalDateTime to = businessDate.plusDays(1).atStartOfDay();
        if (orderRepository.countCreatedBetween(userId, product.skuId(), from, to) >= limit) {
            throw new BusinessException(OrderErrorCode.DAILY_LIMIT_EXCEEDED);
        }
    }

    private void enforceWalletBalance(Long userId, SellableProductSnapshot product) {
        WalletBalanceSnapshot wallet = walletBalanceReader
                .findByUserIdAndCurrency(userId, product.currency())
                .orElseThrow(() -> new BusinessException(OrderErrorCode.WALLET_UNAVAILABLE));
        if (wallet.status() != WalletStatus.ACTIVE) {
            throw new BusinessException(OrderErrorCode.WALLET_UNAVAILABLE);
        }
        if (wallet.availableBalance().compareTo(product.salePrice()) < 0) {
            throw new BusinessException(OrderErrorCode.INSUFFICIENT_BALANCE);
        }
    }

    private CreateOrderResult replay(
            SmsOrder existing, Long requestedSkuId, String requestedReceptionKeyword) {
        if (!existing.matchesCreateRequest(requestedSkuId, requestedReceptionKeyword)) {
            throw new BusinessException(OrderErrorCode.IDEMPOTENCY_CONFLICT);
        }
        reserveFunds(existing);
        return new CreateOrderResult(OrderItem.from(existing), false);
    }

    private void reserveFunds(SmsOrder order) {
        if (order.salePrice().signum() == 0) {
            return;
        }
        try {
            walletLedger.post(new WalletPostingCommand(
                    order.userId(),
                    order.currency(),
                    WalletTransactionType.FREEZE,
                    order.orderNo(),
                    order.salePrice(),
                    OrderFundKeys.freeze(order.orderNo()),
                    null,
                    "订单创建冻结资金"));
        } catch (BusinessException exception) {
            if (exception.errorCode() == WalletErrorCode.ACCOUNT_NOT_FOUND
                    || exception.errorCode() == WalletErrorCode.ACCOUNT_UNAVAILABLE) {
                throw new BusinessException(OrderErrorCode.WALLET_UNAVAILABLE);
            }
            if (exception.errorCode() == WalletErrorCode.INSUFFICIENT_AVAILABLE_BALANCE) {
                throw new BusinessException(OrderErrorCode.INSUFFICIENT_BALANCE);
            }
            if (exception.errorCode() instanceof WalletErrorCode) {
                throw new BusinessException(OrderErrorCode.FUNDS_STATE_CONFLICT);
            }
            throw exception;
        }
    }

    private static NormalizedCreate normalize(CreateOrderCommand command) {
        if (command == null
                || command.userId() == null || command.userId() <= 0
                || command.skuId() == null || command.skuId() <= 0) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return new NormalizedCreate(
                command.userId(),
                command.skuId(),
                normalizeRequired(command.idempotencyKey(), 128),
                normalizeOptional(command.clientIp(), 64),
                normalizeOptional(command.traceId(), 64),
                normalizeReceptionKeyword(command.receptionKeyword()));
    }

    private static NormalizedCustomerCreate normalize(CustomerOrderCreateCommand command) {
        if (command == null || command.userId() == null || command.userId() <= 0) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        String skuCode = normalizeRequired(command.skuCode(), 96)
                .toUpperCase(Locale.ROOT);
        if (!PUBLIC_SKU_CODE.matcher(skuCode).matches()) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return new NormalizedCustomerCreate(
                command.userId(),
                skuCode,
                normalizeRequired(command.idempotencyKey(), 128),
                normalizeOptional(command.clientIp(), 64),
                normalizeOptional(command.traceId(), 64),
                normalizeReceptionKeyword(command.receptionKeyword()));
    }

    private static String normalizeRequired(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return normalized;
    }

    private static String normalizeOptional(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maxLength) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return normalized;
    }

    private static String normalizeReceptionKeyword(String value) {
        String normalized = normalizeOptional(value, 128);
        if (normalized != null && normalized.codePoints()
                .anyMatch(codePoint -> Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return normalized;
    }

    private static String validateReceptionKeyword(ProductType productType, String keyword) {
        if (productType == ProductType.GENERAL_SMS) {
            if (keyword == null) {
                throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
            }
            return keyword;
        }
        if (keyword != null) {
            throw new BusinessException(OrderErrorCode.INVALID_CREATE_REQUEST);
        }
        return null;
    }

    private static String nextOrderNo() {
        return "SO" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    private record NormalizedCreate(
            Long userId,
            Long skuId,
            String idempotencyKey,
            String clientIp,
            String traceId,
            String receptionKeyword) {
    }

    private record NormalizedCustomerCreate(
            Long userId,
            String skuCode,
            String idempotencyKey,
            String clientIp,
            String traceId,
            String receptionKeyword) {
    }
}
