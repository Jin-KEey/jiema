package com.apistation.wallet.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletRechargeChannel;
import com.apistation.wallet.api.WalletRechargeStatus;
import com.apistation.wallet.internal.application.CreateWalletRechargeCommand;
import com.apistation.wallet.internal.application.CreateWalletRechargeResult;
import com.apistation.wallet.internal.application.WalletRechargeItem;
import com.apistation.wallet.internal.application.WalletRechargePage;
import com.apistation.wallet.internal.application.WalletRechargeQuery;
import com.apistation.wallet.internal.application.WalletRechargeQueryService;
import com.apistation.wallet.internal.application.WalletRechargeService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/api/wallet/recharges")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class WalletRechargeController {

    private final WalletRechargeService rechargeService;
    private final WalletRechargeQueryService queryService;

    public WalletRechargeController(
            WalletRechargeService rechargeService,
            WalletRechargeQueryService queryService) {
        this.rechargeService = rechargeService;
        this.queryService = queryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<WalletRechargeItem>> create(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody WalletRechargeCreateRequest request) {
        AuthenticatedUser requiredUser = requireUser(user);
        CreateWalletRechargeResult result = rechargeService.createTest(
                new CreateWalletRechargeCommand(
                        requiredUser.id(),
                        request.currency(),
                        request.amount(),
                        request.idempotencyKey()));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.success(result.recharge()));
    }

    @GetMapping("/{rechargeNo}")
    public ApiResponse<WalletRechargeItem> getMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String rechargeNo) {
        return ApiResponse.success(queryService.getMine(requireUser(user).id(), rechargeNo));
    }

    @GetMapping
    public ApiResponse<WalletRechargePage> searchMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) @Positive Long accountId,
            @RequestParam(required = false)
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @RequestParam(required = false) @Size(max = 32) String channel,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthenticatedUser requiredUser = requireUser(user);
        return ApiResponse.success(queryService.searchMine(requiredUser.id(), new WalletRechargeQuery(
                null,
                accountId,
                currency,
                parseChannel(channel),
                parseStatus(status),
                page,
                size)));
    }

    static WalletRechargeChannel parseChannel(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return WalletRechargeChannel.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
    }

    static WalletRechargeStatus parseStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return WalletRechargeStatus.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_RECHARGE_QUERY);
        }
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }
}
