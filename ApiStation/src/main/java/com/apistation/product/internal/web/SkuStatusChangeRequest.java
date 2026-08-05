package com.apistation.product.internal.web;

import com.apistation.product.api.SkuStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record SkuStatusChangeRequest(
        @NotNull SkuStatus status,
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 255) String reason) {
}
