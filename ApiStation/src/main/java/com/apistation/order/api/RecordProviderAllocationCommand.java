package com.apistation.order.api;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record RecordProviderAllocationCommand(
        String orderNo,
        Long providerId,
        BigDecimal providerCost,
        LocalDateTime allocatedAt) {
}
