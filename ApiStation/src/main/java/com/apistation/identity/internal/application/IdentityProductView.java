package com.apistation.identity.internal.application;

import java.math.BigDecimal;

public record IdentityProductView(BigDecimal price, String currency, long availableCount, long version) { }
