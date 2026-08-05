package com.apistation.order.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record OrderCancelRequest(
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 200) @Pattern(regexp = "^[^\\p{Cc}\\p{Cf}]+$") String reason) {
}
