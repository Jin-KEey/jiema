package com.apistation.wallet.internal.web;

import com.apistation.wallet.api.WalletStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record WalletStatusChangeRequest(
        @NotNull WalletStatus status,
        @NotNull @PositiveOrZero Long version,
        @NotBlank @Size(max = 255) String reason) {
}
