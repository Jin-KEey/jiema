package com.apistation.openapi.internal.web;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.application.ApiClientPrincipal;
import com.apistation.wallet.api.CustomerWalletBalanceReader;
import com.apistation.wallet.api.CustomerWalletBalanceView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/open-api/v1/wallet")
@Tag(name = "Wallet")
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiWalletController {

    private final CustomerWalletBalanceReader balanceReader;

    OpenApiWalletController(CustomerWalletBalanceReader balanceReader) {
        this.balanceReader = balanceReader;
    }

    @GetMapping("/balance")
    @Operation(
            operationId = "getOpenApiWalletBalance",
            summary = "查询本人钱包余额",
            description = "只读既有单币种账户，不会隐式开户或返回账户 ID、状态、版本和流水。")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "固定四位小数余额字符串", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "WALLET_ACCOUNT_NOT_FOUND",
                    content = @Content(schema = @Schema(ref = "#/components/schemas/OpenApiErrorResponse")))
    })
    ApiResponse<WalletBalanceResponse> balance(
            @AuthenticationPrincipal ApiClientPrincipal principal,
            @Parameter(description = "三位币种编码，默认 CNY 并规范化为大写", example = "CNY")
            @RequestParam(defaultValue = "CNY")
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency) {
        ApiClientPrincipal requiredPrincipal = requirePrincipal(principal);
        return ApiResponse.success(WalletBalanceResponse.from(
                balanceReader.getOwned(requiredPrincipal.userId(), currency)));
    }

    private static ApiClientPrincipal requirePrincipal(ApiClientPrincipal principal) {
        if (principal == null) {
            throw new BusinessException(OpenApiErrorCode.API_AUTHENTICATION_FAILED);
        }
        return principal;
    }

    record WalletBalanceResponse(
            @Schema(description = "三位币种编码", example = "CNY")
            String currency,
            @Schema(description = "可用余额，固定四位小数字符串", example = "90.0000", pattern = "^\\d+\\.\\d{4}$")
            String availableBalance,
            @Schema(description = "冻结余额，固定四位小数字符串", example = "10.0000", pattern = "^\\d+\\.\\d{4}$")
            String frozenBalance,
            @Schema(description = "总余额，固定四位小数字符串", example = "100.0000", pattern = "^\\d+\\.\\d{4}$")
            String totalBalance) {

        static WalletBalanceResponse from(CustomerWalletBalanceView balance) {
            return new WalletBalanceResponse(
                    balance.currency(),
                    balance.availableBalance().toPlainString(),
                    balance.frozenBalance().toPlainString(),
                    balance.totalBalance().toPlainString());
        }
    }
}
