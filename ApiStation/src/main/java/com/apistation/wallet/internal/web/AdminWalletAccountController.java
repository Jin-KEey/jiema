package com.apistation.wallet.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.api.WalletErrorCode;
import com.apistation.wallet.api.WalletStatus;
import com.apistation.wallet.internal.application.AdminWalletBalanceAdjustmentCommand;
import com.apistation.wallet.internal.application.AdminWalletBalanceAdjustmentService;
import com.apistation.wallet.internal.application.ChangeWalletAccountStatusCommand;
import com.apistation.wallet.internal.application.WalletAccountItem;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.application.WalletAccountPage;
import com.apistation.wallet.internal.application.WalletAccountQuery;
import com.apistation.wallet.internal.application.WalletAccountQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/admin-api/wallet/accounts")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminWalletAccountController {

    private final WalletAccountManagementService managementService;
    private final WalletAccountQueryService queryService;
    private final AdminWalletBalanceAdjustmentService balanceAdjustmentService;

    public AdminWalletAccountController(
            WalletAccountManagementService managementService,
            WalletAccountQueryService queryService,
            AdminWalletBalanceAdjustmentService balanceAdjustmentService) {
        this.managementService = managementService;
        this.queryService = queryService;
        this.balanceAdjustmentService = balanceAdjustmentService;
    }

    @GetMapping("/{accountId}")
    public ApiResponse<WalletAccountItem> get(@PathVariable @Positive Long accountId) {
        return ApiResponse.success(queryService.get(accountId));
    }

    @GetMapping
    public ApiResponse<WalletAccountPage> search(
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false)
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(queryService.search(new WalletAccountQuery(
                userId, currency, parseStatus(status), page, size)));
    }

    @PatchMapping("/{accountId}/status")
    public ApiResponse<WalletAccountItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long accountId,
            @Valid @RequestBody WalletStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(managementService.changeStatus(new ChangeWalletAccountStatusCommand(
                accountId,
                request.status(),
                request.version(),
                request.reason().strip(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"))));
    }

    @PostMapping("/{accountId}/balance-adjustment")
    public ApiResponse<WalletAccountItem> adjustBalance(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long accountId,
            @Valid @RequestBody AdminWalletBalanceAdjustmentRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(balanceAdjustmentService.adjust(new AdminWalletBalanceAdjustmentCommand(
                accountId,
                request.operation(),
                request.amount(),
                request.idempotencyKey(),
                request.reason().strip(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"))));
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static WalletStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return WalletStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(WalletErrorCode.INVALID_ACCOUNT_QUERY);
        }
    }
}
