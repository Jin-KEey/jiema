package com.apistation.wallet.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.wallet.internal.application.OpenWalletAccountCommand;
import com.apistation.wallet.internal.application.OpenWalletAccountResult;
import com.apistation.wallet.internal.application.WalletAccountItem;
import com.apistation.wallet.internal.application.WalletAccountManagementService;
import com.apistation.wallet.internal.application.WalletAccountQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/wallet/accounts")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class WalletAccountController {

    private final WalletAccountManagementService managementService;
    private final WalletAccountQueryService queryService;

    public WalletAccountController(
            WalletAccountManagementService managementService,
            WalletAccountQueryService queryService) {
        this.managementService = managementService;
        this.queryService = queryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<WalletAccountItem>> open(
            @AuthenticationPrincipal AuthenticatedUser user,
            @Valid @RequestBody WalletOpenRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredUser = requireUser(user);
        OpenWalletAccountResult result = managementService.open(new OpenWalletAccountCommand(
                requiredUser.id(),
                request.currency(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        HttpStatus status = result.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.success(result.account()));
    }

    @GetMapping
    public ApiResponse<List<WalletAccountItem>> findMine(
            @AuthenticationPrincipal AuthenticatedUser user) {
        AuthenticatedUser requiredUser = requireUser(user);
        return ApiResponse.success(queryService.findMine(requiredUser.id()));
    }

    @GetMapping("/{currency}")
    public ApiResponse<WalletAccountItem> getMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable
            @Size(min = 3, max = 3)
            @Pattern(regexp = "^[A-Za-z]{3}$") String currency) {
        AuthenticatedUser requiredUser = requireUser(user);
        return ApiResponse.success(queryService.getMine(requiredUser.id(), currency));
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }
}
