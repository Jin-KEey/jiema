package com.apistation.product.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.SkuStatus;
import com.apistation.product.internal.application.ChangeSkuStatusCommand;
import com.apistation.product.internal.application.CreateSkuCommand;
import com.apistation.product.internal.application.DeleteSkuCommand;
import com.apistation.product.internal.application.SkuItem;
import com.apistation.product.internal.application.SkuManagementService;
import com.apistation.product.internal.application.SkuPage;
import com.apistation.product.internal.application.SkuQuery;
import com.apistation.product.internal.application.SkuQueryService;
import com.apistation.product.internal.application.UpdateSkuCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/admin-api/skus")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminSkuController {

    private final SkuManagementService skuManagementService;
    private final SkuQueryService skuQueryService;

    public AdminSkuController(
            SkuManagementService skuManagementService,
            SkuQueryService skuQueryService) {
        this.skuManagementService = skuManagementService;
        this.skuQueryService = skuQueryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<SkuItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody SkuCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        SkuItem item = skuManagementService.create(new CreateSkuCommand(
                request.skuCode(),
                request.countryId(),
                request.serviceId(),
                request.operatorCode(),
                request.salePrice(),
                request.currency(),
                request.validitySeconds(),
                request.dailyLimitPerUser(),
                request.sortNo(),
                request.status(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(item));
    }

    @GetMapping("/{skuId}")
    public ApiResponse<SkuItem> get(@PathVariable @Positive Long skuId) {
        return ApiResponse.success(skuQueryService.get(skuId));
    }

    @GetMapping
    public ApiResponse<SkuPage> search(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(required = false) @Positive Long countryId,
            @RequestParam(required = false) @Positive Long serviceId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(skuQueryService.search(new SkuQuery(
                keyword, parseStatus(status), countryId, serviceId, page, size)));
    }

    @PutMapping("/{skuId}")
    public ApiResponse<SkuItem> update(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @Valid @RequestBody SkuUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(skuManagementService.update(new UpdateSkuCommand(
                skuId,
                request.skuCode(),
                request.countryId(),
                request.serviceId(),
                request.operatorCode(),
                request.salePrice(),
                request.currency(),
                request.validitySeconds(),
                request.dailyLimitPerUser(),
                request.sortNo(),
                request.version(),
                request.reason().strip(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"))));
    }

    @PatchMapping("/{skuId}/status")
    public ApiResponse<SkuItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @Valid @RequestBody SkuStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(skuManagementService.changeStatus(new ChangeSkuStatusCommand(
                skuId,
                request.status(),
                request.version(),
                request.reason().strip(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId"))));
    }

    @DeleteMapping("/{skuId}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @RequestParam @PositiveOrZero long version,
            @RequestParam @NotBlank @Size(max = 255) String reason,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        skuManagementService.delete(new DeleteSkuCommand(
                skuId,
                version,
                reason.strip(),
                requiredOperator.id(),
                httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return ApiResponse.success(null);
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static SkuStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return SkuStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ProductErrorCode.INVALID_SKU_QUERY);
        }
    }
}
