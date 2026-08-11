package com.apistation.product.internal.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record EntityRestoreRequest(
        @NotNull @PositiveOrZero Long version,
        @Size(max = 255) String reason) {
}
