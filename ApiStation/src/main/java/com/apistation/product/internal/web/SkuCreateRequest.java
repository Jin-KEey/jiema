package com.apistation.product.internal.web;

import com.apistation.product.api.SkuStatus;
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

record SkuCreateRequest(
        @NotBlank
        @Size(max = 96)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,95}$")
        String skuCode,

        @NotNull @Positive Long countryId,

        @NotNull @Positive Long serviceId,

        @Size(max = 64)
        @Pattern(regexp = "^$|^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$")
        String operatorCode,

        @NotNull
        @DecimalMin("0.0000")
        @Digits(integer = 15, fraction = 4)
        BigDecimal salePrice,

        @Size(min = 3, max = 3)
        @Pattern(regexp = "^$|^[A-Za-z]{3}$")
        String currency,

        @Positive Integer validitySeconds,

        @Positive Integer dailyLimitPerUser,

        @PositiveOrZero int sortNo,

        SkuStatus status,

        ProductType productType) {
}
