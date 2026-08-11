package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.provider.api.CustomerOrderReceptionView;
import com.apistation.provider.internal.application.CustomerOrderReceptionQueryService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/orders")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class CustomerOrderReceptionController {

    private final CustomerOrderReceptionQueryService queryService;

    public CustomerOrderReceptionController(CustomerOrderReceptionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/{orderNo}/reception")
    public ApiResponse<CustomerOrderReceptionView> getMine(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable @Size(min = 1, max = 64) String orderNo,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store, max-age=0");
        return ApiResponse.success(queryService.getMine(requireUser(user).id(), orderNo, page, size));
    }

    private static AuthenticatedUser requireUser(AuthenticatedUser user) {
        if (user == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return user;
    }
}
