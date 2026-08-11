package com.apistation.openapi.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record AdminApiClientDisableRequest(
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 255) String reason) {
}
