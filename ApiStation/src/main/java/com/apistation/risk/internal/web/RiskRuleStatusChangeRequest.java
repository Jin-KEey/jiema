package com.apistation.risk.internal.web;

import com.apistation.risk.api.RiskRuleStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

record RiskRuleStatusChangeRequest(
        @NotNull
        RiskRuleStatus status,

        @PositiveOrZero
        long version,

        @NotBlank @Size(max = 255)
        String reason) {
}
