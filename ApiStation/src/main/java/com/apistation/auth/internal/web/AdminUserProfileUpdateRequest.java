package com.apistation.auth.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record AdminUserProfileUpdateRequest(
        @Size(max = 64, message = "昵称不能超过 64 个字符")
        String nickname,

        @PositiveOrZero(message = "版本号不能为负数")
        long version,

        @NotBlank(message = "修改原因不能为空")
        @Size(max = 255, message = "修改原因不能超过 255 个字符")
        String reason) {
}
