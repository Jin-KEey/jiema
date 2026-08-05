package com.apistation.risk.internal.web;

import com.apistation.risk.api.RiskEventStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

record RiskEventStatusChangeRequest(
        @NotNull
        RiskEventStatus status,

        @NotBlank @Size(max = 512)
        String remark) {
}
