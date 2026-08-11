package com.apistation.provider.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record ProviderMappingStatusRequest(
        @NotBlank
        @Pattern(regexp = "^(?i:ACTIVE|INACTIVE)$")
        String status,

        @PositiveOrZero
        long version,

        @NotBlank
        @Size(max = 255)
        String reason) {
}
