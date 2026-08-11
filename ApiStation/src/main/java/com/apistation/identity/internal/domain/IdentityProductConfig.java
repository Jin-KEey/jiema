package com.apistation.identity.internal.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record IdentityProductConfig(Long id, BigDecimal price, String currency, long version, LocalDateTime updatedAt) {
}
