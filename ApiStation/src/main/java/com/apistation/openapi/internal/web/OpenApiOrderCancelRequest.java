package com.apistation.openapi.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Schema(
        name = "OpenApiOrderCancelRequest",
        description = "本人订单取消请求；不接受数据库 version",
        example = "{\"reason\":\"customer requested cancellation\"}")
record OpenApiOrderCancelRequest(
        @Schema(
                description = "1–200 字符取消原因，不允许控制或格式字符",
                example = "customer requested cancellation",
                maxLength = 200)
        @NotBlank
        @Size(max = 200)
        @Pattern(regexp = "^[^\\p{Cc}\\p{Cf}]+$")
        String reason) {
}
