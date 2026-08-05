package com.apistation.openapi.internal.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record ApiClientSecretResetRequest(
        @PositiveOrZero long version,
        @Future LocalDateTime expiresAt,
        @NotBlank @Size(max = 255) String reason,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(max = 72) String currentPassword) {

    @Override
    public String toString() {
        return "ApiClientSecretResetRequest[currentPassword=[REDACTED]]";
    }
}
