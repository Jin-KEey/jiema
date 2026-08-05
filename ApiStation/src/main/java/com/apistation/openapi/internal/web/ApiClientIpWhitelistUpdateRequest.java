package com.apistation.openapi.internal.web;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ApiClientIpWhitelistUpdateRequest(
        @PositiveOrZero long version,
        @NotNull @Size(max = 64)
        List<@Valid @NotBlank @Size(max = 64) String> ipWhitelist,
        @NotBlank @Size(max = 255) String reason,
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        @NotBlank @Size(max = 72) String currentPassword) {

    public ApiClientIpWhitelistUpdateRequest {
        ipWhitelist = ipWhitelist == null ? null : List.copyOf(ipWhitelist);
    }

    @Override
    public String toString() {
        return "ApiClientIpWhitelistUpdateRequest[currentPassword=[REDACTED]]";
    }
}
