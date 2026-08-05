package com.apistation.product.internal.web;

import com.apistation.product.api.CountryStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record CountryCreateRequest(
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

        CountryStatus status) {
}
