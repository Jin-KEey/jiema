package com.apistation.product.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record CountryUpdateRequest(
        @NotBlank
        @Size(max = 8)
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{1,7}$")
        String countryCode,

        @Size(max = 16)
        @Pattern(regexp = "^$|^\\+[1-9]\\d{0,5}$")
        String dialCode,

        @NotBlank
        @Size(max = 128)
        String nameCn,

        @Size(max = 128)
        String nameEn,

        @Size(max = 512)
        @Pattern(regexp = "^$|^https?://\\S+$")
        String iconUrl,

        @PositiveOrZero
        int sortNo,

        @NotNull
        @PositiveOrZero
        Long version,

        @NotBlank
        @Size(max = 255)
        String reason) {
}
