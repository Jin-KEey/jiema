package com.apistation.openapi.internal.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDateTime;

public record ApiClientCreateRequest(
        @NotBlank @Size(max = 128) String clientName,
        @Min(1) @Max(10_000) Integer rateLimitPerMinute,
        @Future LocalDateTime expiresAt,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(max = 72) String currentPassword) {

    @Override
    public String toString() {
        return "ApiClientCreateRequest[currentPassword=[REDACTED]]";
    }
}
