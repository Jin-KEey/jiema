package com.apistation.risk.internal.web;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record RiskRateLimitRuleUpdateRequest(
        @NotBlank @Size(max = 128)
        String ruleName,

        @NotNull
        RiskRuleScope scope,

        @Min(0) @Max(10_000)
        int priority,

        @NotBlank @Size(max = 16)
        @Pattern(regexp = "^(\\*|[A-Za-z]{3,16})$")
        String httpMethod,

        @NotBlank @Size(max = 256)
        String pathPattern,

        @Min(1) @Max(10_000)
        int limit,

        @Min(1) @Max(3_600)
        int windowSeconds,

        RiskLevel riskLevel,

        @PositiveOrZero
        long version,

        @NotBlank @Size(max = 255)
        String reason) {
}
