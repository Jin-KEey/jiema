package com.apistation.openapi.internal.web;

import com.apistation.common.api.response.ApiResponse;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/open-api/v1")
@Tag(name = "Authentication")
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiAuthenticationController {

    @GetMapping("/ping")
    @Operation(
            operationId = "pingOpenApi",
            summary = "验证签名认证",
            description = "不访问供应商或业务数据；成功表示五个签名头、来源 IP 和 nonce 均已通过。")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200", description = "认证成功", useReturnTypeSchema = true)
    ApiResponse<AuthenticationProbeResponse> ping(
            @AuthenticationPrincipal ApiClientPrincipal principal) {
        return ApiResponse.success(new AuthenticationProbeResponse(
                principal.clientId(), "OK"));
    }

    record AuthenticationProbeResponse(
            @Schema(description = "当前已认证的公开 Client ID", example = "example-client-id")
            String clientId,
            @Schema(description = "固定探针结果", example = "OK", allowableValues = "OK")
            String status) {
    }
}
