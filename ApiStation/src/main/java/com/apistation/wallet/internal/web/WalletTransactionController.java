package com.apistation.wallet.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletTransactionDirection;
import com.apistation.wallet.api.WalletTransactionType;
import com.apistation.wallet.internal.application.WalletTransactionItem;
import com.apistation.wallet.internal.application.WalletTransactionPage;
import com.apistation.wallet.internal.application.WalletTransactionQuery;
import com.apistation.wallet.internal.application.WalletTransactionQueryService;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/api/wallet/transactions")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class WalletTransactionController {

    private final WalletTransactionQueryService queryService;

    public WalletTransactionController(WalletTransactionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/{transactionNo}")
    public ApiResponse<WalletTransactionItem> getMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String transactionNo) {
        return ApiResponse.success(queryService.getMine(requireUser(user).id(), transactionNo));
    }

    @GetMapping
    public ApiResponse<WalletTransactionPage> searchMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(required = false) @Positive Long accountId,
            @RequestParam(required = false)
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @RequestParam(required = false) @Size(max = 32) String type,
            @RequestParam(required = false) @Size(max = 16) String direction,
            @RequestParam(required = false) @Size(max = 64) String bizNo,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        AuthenticatedUser requiredUser = requireUser(user);
        return ApiResponse.success(queryService.searchMine(requiredUser.id(), new WalletTransactionQuery(
                null,
                accountId,
                currency,
                parseType(type),
                parseDirection(direction),
                bizNo,
                page,
                size)));
    }

    static WalletTransactionType parseType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return WalletTransactionType.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
    }

    static WalletTransactionDirection parseDirection(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return WalletTransactionDirection.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_TRANSACTION_QUERY);
        }
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }
}
