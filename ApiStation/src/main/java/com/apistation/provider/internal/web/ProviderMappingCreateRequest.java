package com.apistation.provider.internal.web;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

record ProviderMappingCreateRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$")
        String providerCode,

        @NotBlank
        @Size(max = 128)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$")
        String externalProductCode,

        @Size(max = 128)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$")
        String externalProductUid,

        @NotNull
        @DecimalMin("0.0000")
        @Digits(integer = 15, fraction = 4)
        BigDecimal providerCost,

        @NotBlank
        @Pattern(regexp = "^[A-Za-z]{3}$")
        String currency,

        @PositiveOrZero
        int routePriority,

        @NotBlank
        @Pattern(regexp = "^(?i:ACTIVE|INACTIVE)$")
        String status,

        @NotBlank
        @Size(max = 255)
        String reason) {
}
