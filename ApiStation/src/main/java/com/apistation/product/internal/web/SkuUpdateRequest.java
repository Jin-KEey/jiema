package com.apistation.product.internal.web;

import com.apistation.product.api.ProductType;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

record SkuUpdateRequest(
        @NotBlank
        @Size(max = 96)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,95}$")
        String skuCode,

        @NotNull @Positive Long countryId,

        @NotNull @Positive Long serviceId,

        @NotBlank
        @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$")
        String operatorCode,

        @NotNull
        @DecimalMin("0.0000")
        @Digits(integer = 15, fraction = 4)
        BigDecimal salePrice,

        @NotBlank
        @Size(min = 3, max = 3)
        @Pattern(regexp = "^[A-Za-z]{3}$")
        String currency,

        @NotNull @Positive Integer validitySeconds,

        @Positive Integer dailyLimitPerUser,

        @PositiveOrZero int sortNo,

        @NotNull @PositiveOrZero Long version,

        @Size(max = 255) String reason,

        ProductType productType) {
}
