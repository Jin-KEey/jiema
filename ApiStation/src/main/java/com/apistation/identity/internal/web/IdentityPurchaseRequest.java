package com.apistation.identity.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record IdentityPurchaseRequest(@NotBlank @Size(max = 128) String idempotencyKey) { }
