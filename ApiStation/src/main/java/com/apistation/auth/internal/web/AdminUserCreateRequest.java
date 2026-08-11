package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.PasswordPolicy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdminUserCreateRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 4, max = 32, message = "用户名长度必须在 4 到 32 个字符之间")
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]*$", message = "用户名必须以字母开头，且只能包含字母、数字和下划线")
        String username,

        @NotBlank(message = "初始密码不能为空")
        @Size(min = PasswordPolicy.MINIMUM_LENGTH, max = PasswordPolicy.MAXIMUM_LENGTH,
                message = "密码长度必须在 8 到 72 个字符之间")
        @Pattern(regexp = PasswordPolicy.STRONG_PASSWORD_REGEX, message = PasswordPolicy.VALIDATION_MESSAGE)
        String password,

        @Size(max = 64, message = "昵称不能超过 64 个字符")
        String nickname,

        @NotBlank(message = "创建原因不能为空")
        @Size(max = 255, message = "创建原因不能超过 255 个字符")
        String reason) {
}
