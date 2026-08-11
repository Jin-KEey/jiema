package com.apistation.identity.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.identity.internal.application.IdentityInventoryService;
import com.apistation.identity.internal.application.IdentityProductView;
import com.apistation.identity.internal.application.IdentityPurchaseItem;
import com.apistation.identity.internal.application.IdentityPurchasePage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/identity")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "apistation.identity", name = "enabled", havingValue = "true")
public class IdentityPurchaseController {
    private final IdentityInventoryService service;
    public IdentityPurchaseController(IdentityInventoryService service) { this.service = service; }

    @GetMapping("/product")
    public ResponseEntity<ApiResponse<IdentityProductView>> product() { return noStore(ApiResponse.success(service.product())); }

    @PostMapping("/purchases")
    public ResponseEntity<ApiResponse<IdentityPurchaseItem>> purchase(@AuthenticationPrincipal AuthenticatedUser user, @Valid @RequestBody IdentityPurchaseRequest body, HttpServletRequest request) {
        if (user == null) throw new BusinessException(com.apistation.auth.api.AuthErrorCode.AUTHENTICATION_REQUIRED);
        return noStore(ApiResponse.success(service.purchase(user.id(), body.idempotencyKey(), request.getRemoteAddr(), MDC.get("requestId"))));
    }

    @GetMapping("/purchases")
    public ResponseEntity<ApiResponse<IdentityPurchasePage>> purchases(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        if (user == null) throw new BusinessException(com.apistation.auth.api.AuthErrorCode.AUTHENTICATION_REQUIRED);
        return noStore(ApiResponse.success(service.purchases(user.id(), page, size)));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(ApiResponse<T> body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
