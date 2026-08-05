package com.apistation.wallet.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record WalletOpenRequest(
        @NotBlank
        @Size(min = 3, max = 3)
        @Pattern(regexp = "^[A-Za-z]{3}$")
        String currency) {
}
