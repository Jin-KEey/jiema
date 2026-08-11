package com.apistation.provider.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ProviderStatusChangeRequest(
        @NotBlank
        @Pattern(regexp = "ACTIVE|MAINTENANCE") String status,
        @PositiveOrZero long version,
        @NotBlank @Size(min = 3, max = 255) String reason) {
}
