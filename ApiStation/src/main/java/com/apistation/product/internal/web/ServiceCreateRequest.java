package com.apistation.product.internal.web;

import com.apistation.product.api.ServiceStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record ServiceCreateRequest(
        @NotBlank
        @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,63}$")
        String serviceCode,

        @NotBlank
        @Size(max = 128)
        String serviceName,

        @Size(max = 128)
        String platformName,

        @Size(max = 512)
        String description,

        @Size(max = 512)
        @Pattern(regexp = "^$|^https?://\\S+$")
        String iconUrl,

        @PositiveOrZero
        int sortNo,

        ServiceStatus status) {
}
