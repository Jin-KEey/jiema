package com.apistation.order.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record OrderCreateRequest(
        @NotNull @Positive Long skuId,
        @NotBlank @Size(max = 128) String idempotencyKey,
        @Size(max = 128) String receptionKeyword) {
}
