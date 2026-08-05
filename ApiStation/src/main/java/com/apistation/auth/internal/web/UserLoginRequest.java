package com.apistation.auth.internal.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UserLoginRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 4, max = 32, message = "用户名长度必须在 4 到 32 个字符之间")
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9_]*$", message = "用户名格式不正确")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(max = 72, message = "密码不能超过 72 个字符")
        String password) {
}
