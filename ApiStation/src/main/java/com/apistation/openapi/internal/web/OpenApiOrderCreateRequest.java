package com.apistation.openapi.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(
        name = "OpenApiOrderCreateRequest",
        description = "公开下单请求；业务幂等键与签名 nonce 是两个不同的值",
        example = "{\"skuCode\":\"EXAMPLE-SKU\",\"idempotencyKey\":\"order-example-001\"}")
record OpenApiOrderCreateRequest(
        @Schema(description = "公开 SKU 编码", example = "EXAMPLE-SKU", maxLength = 96)
        @NotBlank @Size(max = 96) String skuCode,
        @Schema(
                description = "用户范围业务幂等键；相同键只能绑定同一 SKU",
                example = "order-example-001",
                maxLength = 128)
        @NotBlank @Size(max = 128) String idempotencyKey,
        @Schema(
                description = "GENERAL_SMS 商品必填的短信关键词；验证码商品不填写",
                example = "网易",
                maxLength = 128)
        @Size(max = 128) String receptionKeyword) {
}
