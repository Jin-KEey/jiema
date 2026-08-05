package com.apistation.risk.internal.web;

import com.apistation.risk.api.RiskLevel;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

record RiskBlacklistRuleCreateRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_-]{2,63}$")
        String ruleCode,

        @NotBlank @Size(max = 128)
        String ruleName,

        @NotNull
        RiskRuleScope scope,

        @Min(0) @Max(10_000)
        int priority,

        @Size(max = 64)
        String subjectValue,

        @NotBlank @Size(max = 16)
        @Pattern(regexp = "^(\\*|[A-Za-z]{3,16})$")
        String httpMethod,

        @NotBlank @Size(max = 256)
        String pathPattern,

        RiskLevel riskLevel,

        RiskRuleStatus status) {
}
