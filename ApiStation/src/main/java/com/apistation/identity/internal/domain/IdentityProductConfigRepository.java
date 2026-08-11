package com.apistation.identity.internal.domain;

import java.math.BigDecimal;

public interface IdentityProductConfigRepository {
    IdentityProductConfig get();
    IdentityProductConfig update(BigDecimal price, String currency, long expectedVersion);
}
