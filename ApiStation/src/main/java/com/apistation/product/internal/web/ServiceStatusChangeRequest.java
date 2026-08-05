package com.apistation.product.internal.web;

import com.apistation.product.api.ServiceStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record ServiceStatusChangeRequest(
        @NotNull ServiceStatus status,
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 255) String reason) {
}
