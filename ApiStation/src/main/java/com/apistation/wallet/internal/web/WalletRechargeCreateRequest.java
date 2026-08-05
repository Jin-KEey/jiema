package com.apistation.wallet.internal.web;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record WalletRechargeCreateRequest(
        @NotBlank
        @Size(min = 3, max = 3)
        @Pattern(regexp = "^[A-Za-z]{3}$") String currency,

        @NotNull
        @DecimalMin(value = "0.0001")
        @Digits(integer = 15, fraction = 4) BigDecimal amount,

        @NotBlank
        @Size(max = 128) String idempotencyKey) {
}
