package com.apistation.order.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderFundOperation;
import com.apistation.order.api.OrderFundResult;
import com.apistation.order.api.OrderFunds;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.wallet.api.WalletLedger;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletPostingCommand;
import com.apistation.wallet.api.WalletPostingResult;
import com.apistation.wallet.api.WalletTransactionReference;
import com.apistation.wallet.api.WalletTransactionReferenceReader;
import com.apistation.wallet.api.WalletTransactionType;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderFundsService implements OrderFunds {

    private final SmsOrderRepository orderRepository;
    private final WalletLedger walletLedger;
    private final WalletTransactionReferenceReader referenceReader;
    private final OperationalMetrics operationalMetrics;

    @Autowired
    public OrderFundsService(
            SmsOrderRepository orderRepository,
            WalletLedger walletLedger,
            WalletTransactionReferenceReader referenceReader,
            OperationalMetrics operationalMetrics) {
        this.orderRepository = orderRepository;
        this.walletLedger = walletLedger;
        this.referenceReader = referenceReader;
        this.operationalMetrics = operationalMetrics;
    }

    public OrderFundsService(
            SmsOrderRepository orderRepository,
            WalletLedger walletLedger,
            WalletTransactionReferenceReader referenceReader) {
        this(orderRepository, walletLedger, referenceReader, OperationalMetrics.noop());
    }

    @Override
    @Transactional
    public OrderFundResult debit(String orderNo) {
        try {
            SmsOrder order = getOrder(orderNo);
            OrderFundResult result = postFromReference(
                    order,
                    OrderFundOperation.DEBIT,
                    WalletTransactionType.DEBIT,
                    OrderFundKeys.debit(order.orderNo()),
                    OrderFundKeys.freeze(order.orderNo()),
                    WalletTransactionType.FREEZE,
                    OrderErrorCode.FUNDS_NOT_RESERVED,
                    "订单冻结金额扣款");
            recordFunds(result);
            return result;
        } catch (RuntimeException exception) {
            operationalMetrics.recordOrderFunds("DEBIT", "FAILED");
            throw exception;
        }
    }

    @Override
    @Transactional
    public OrderFundResult unfreeze(String orderNo) {
        try {
            SmsOrder order = getOrder(orderNo);
            OrderFundResult result = postFromReference(
                    order,
                    OrderFundOperation.UNFREEZE,
                    WalletTransactionType.UNFREEZE,
                    OrderFundKeys.unfreeze(order.orderNo()),
                    OrderFundKeys.freeze(order.orderNo()),
                    WalletTransactionType.FREEZE,
                    OrderErrorCode.FUNDS_NOT_RESERVED,
                    "订单冻结金额解冻");
            recordFunds(result);
            return result;
        } catch (RuntimeException exception) {
            operationalMetrics.recordOrderFunds("UNFREEZE", "FAILED");
            throw exception;
        }
    }

    @Override
    @Transactional
    public OrderFundResult refund(String orderNo) {
        try {
            SmsOrder order = getOrder(orderNo);
            OrderFundResult result = postFromReference(
                    order,
                    OrderFundOperation.REFUND,
                    WalletTransactionType.REFUND,
                    OrderFundKeys.refund(order.orderNo()),
                    OrderFundKeys.debit(order.orderNo()),
                    WalletTransactionType.DEBIT,
                    OrderErrorCode.FUNDS_NOT_DEBITED,
                    "订单扣款退款");
            recordFunds(result);
            return result;
        } catch (RuntimeException exception) {
            operationalMetrics.recordOrderFunds("REFUND", "FAILED");
            throw exception;
        }
    }

    private void recordFunds(OrderFundResult result) {
        String outcome = result.replayed()
                ? "REPLAYED"
                : result.applied() ? "SUCCESS" : "SKIPPED";
        operationalMetrics.recordOrderFunds(result.operation().name(), outcome);
    }

    private OrderFundResult postFromReference(
            SmsOrder order,
            OrderFundOperation operation,
            WalletTransactionType transactionType,
            String idempotencyKey,
            String sourceIdempotencyKey,
            WalletTransactionType expectedSourceType,
            OrderErrorCode missingReferenceCode,
            String remark) {
        if (order.salePrice().signum() == 0) {
            return new OrderFundResult(
                    order.orderNo(), operation, order.salePrice(), order.currency(),
                    null, null, false, false);
        }
        WalletTransactionReference source = referenceReader
                .findByUserIdAndIdempotencyKey(order.userId(), sourceIdempotencyKey)
                .orElseThrow(() -> new BusinessException(missingReferenceCode));
        validateSource(order, source, expectedSourceType);
        try {
            WalletPostingResult posting = walletLedger.post(new WalletPostingCommand(
                    order.userId(),
                    order.currency(),
                    transactionType,
                    order.orderNo(),
                    order.salePrice(),
                    idempotencyKey,
                    source.transactionNo(),
                    remark));
            return toResult(order, operation, posting);
        } catch (BusinessException exception) {
            throw mapFundsFailure(exception);
        }
    }

    private SmsOrder getOrder(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw new BusinessException(OrderErrorCode.INVALID_FUNDS_REQUEST);
        }
        String normalized = orderNo.strip();
        if (normalized.length() > 64) {
            throw new BusinessException(OrderErrorCode.INVALID_FUNDS_REQUEST);
        }
        return orderRepository.findByOrderNo(normalized)
                .orElseThrow(() -> new BusinessException(OrderErrorCode.ORDER_NOT_FOUND));
    }

    private static void validateSource(
            SmsOrder order,
            WalletTransactionReference source,
            WalletTransactionType expectedType) {
        if (!order.userId().equals(source.userId())
                || source.type() != expectedType
                || !order.orderNo().equals(source.bizNo())
                || order.salePrice().compareTo(source.amount()) != 0
                || !order.currency().equals(source.currency())) {
            throw new BusinessException(OrderErrorCode.FUNDS_STATE_CONFLICT);
        }
    }

    private static BusinessException mapFundsFailure(BusinessException exception) {
        if (exception.errorCode() instanceof WalletErrorCode) {
            return new BusinessException(OrderErrorCode.FUNDS_STATE_CONFLICT);
        }
        return exception;
    }

    private static OrderFundResult toResult(
            SmsOrder order,
            OrderFundOperation operation,
            WalletPostingResult posting) {
        return new OrderFundResult(
                order.orderNo(),
                operation,
                posting.amount(),
                posting.currency(),
                posting.transactionNo(),
                posting.referenceTransactionNo(),
                true,
                posting.replayed());
    }
}
