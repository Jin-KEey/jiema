package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record AdminUserPasswordResetRequest(
        @NotBlank(message = "新密码不能为空")
        @Size(min = PasswordPolicy.MINIMUM_LENGTH, max = PasswordPolicy.MAXIMUM_LENGTH,
                message = "密码长度必须在 8 到 72 个字符之间")
        @Pattern(regexp = PasswordPolicy.STRONG_PASSWORD_REGEX, message = PasswordPolicy.VALIDATION_MESSAGE)
        String newPassword,

        @PositiveOrZero(message = "版本号不能为负数")
        long version,

        @NotBlank(message = "重置原因不能为空")
        @Size(max = 255, message = "重置原因不能超过 255 个字符")
        String reason) {
}
