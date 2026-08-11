package com.apistation.identity.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IdentityInventoryCreateRequest(
        @NotBlank @Size(max = 64) String name,
        @NotBlank @Size(max = 32) String identityNumber) {
}
