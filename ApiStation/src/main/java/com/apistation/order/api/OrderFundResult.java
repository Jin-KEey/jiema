package com.apistation.order.api;

import java.math.BigDecimal;

public record OrderFundResult(
        String orderNo,
        OrderFundOperation operation,
        BigDecimal amount,
        String currency,
        String transactionNo,
        String referenceTransactionNo,
        boolean applied,
        boolean replayed) {
}
