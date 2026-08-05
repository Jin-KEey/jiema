package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserPasswordChangeRequest(
        @NotBlank(message = "当前密码不能为空")
        @Size(max = PasswordPolicy.MAXIMUM_LENGTH, message = "当前密码不能超过 72 个字符")
        String currentPassword,

        @NotBlank(message = "新密码不能为空")
        @Size(
                min = PasswordPolicy.MINIMUM_LENGTH,
                max = PasswordPolicy.MAXIMUM_LENGTH,
                message = "新密码长度必须在 8 到 72 个字符之间")
        @Pattern(
                regexp = PasswordPolicy.STRONG_PASSWORD_REGEX,
                message = PasswordPolicy.VALIDATION_MESSAGE)
        String newPassword) {
}
