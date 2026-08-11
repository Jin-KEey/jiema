package com.apistation.wallet.internal.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record AdminWalletBalanceAdjustmentRequest(
        @NotBlank
        @Pattern(regexp = "(?i)INCREASE|ZERO")
        String operation,
        @DecimalMin(value = "0.0001")
        @DecimalMax(value = "999999999999999.9999")
        @Digits(integer = 15, fraction = 4)
        BigDecimal amount,
        @NotBlank
        @Size(max = 128)
        String idempotencyKey,
        @NotBlank
        @Size(max = 255)
        String reason) {
}
