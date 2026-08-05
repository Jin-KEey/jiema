package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.ManagedUserStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UserStatusChangeRequest(
        @NotNull(message = "目标状态不能为空")
        ManagedUserStatus status,

        @NotBlank(message = "状态变更原因不能为空")
        @Size(max = 255, message = "状态变更原因不能超过 255 个字符")
        String reason) {
}
