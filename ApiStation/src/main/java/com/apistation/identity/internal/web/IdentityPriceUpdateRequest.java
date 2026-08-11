package com.apistation.identity.internal.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record IdentityPriceUpdateRequest(@NotNull @Positive BigDecimal price, long version, @Size(max = 255) String reason) { }
