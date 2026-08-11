package com.apistation.provider.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.provider.api.ProviderCatalogCountry;
import com.apistation.provider.api.ProviderCatalogServiceItem;
import com.apistation.provider.internal.application.ChangeProviderMappingStatusCommand;
import com.apistation.provider.internal.application.CreateProviderMappingCommand;
import com.apistation.provider.internal.application.ProviderMappingItem;
import com.apistation.provider.internal.application.ProviderMappingManagementService;
import com.apistation.provider.internal.application.UpdateProviderMappingCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Validated
@RestController
@RequestMapping("/admin-api")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminProviderProductMappingController {

    private final ProviderMappingManagementService mappingService;

    public AdminProviderProductMappingController(ProviderMappingManagementService mappingService) {
        this.mappingService = mappingService;
    }

    @GetMapping("/skus/{skuId}/provider-mappings")
    public ResponseEntity<ApiResponse<List<ProviderMappingItem>>> list(
            @PathVariable @Positive Long skuId) {
        return noStore(ApiResponse.success(mappingService.list(skuId)));
    }

    @PostMapping("/skus/{skuId}/provider-mappings")
    public ResponseEntity<ApiResponse<ProviderMappingItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @Valid @RequestBody ProviderMappingCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                mappingService.create(new CreateProviderMappingCommand(
                        skuId, request.providerCode(), request.externalProductCode(),
                        request.externalProductUid(),
                        request.providerCost(), request.currency(), request.routePriority(),
                        request.status(), request.reason().strip(), requiredOperator.id(),
                        httpRequest.getRemoteAddr(), MDC.get("requestId")))));
    }

    @PutMapping("/skus/{skuId}/provider-mappings/{mappingId}")
    public ApiResponse<ProviderMappingItem> update(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @PathVariable @Positive Long mappingId,
            @Valid @RequestBody ProviderMappingUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(mappingService.update(new UpdateProviderMappingCommand(
                skuId, mappingId, request.externalProductCode(), request.externalProductUid(), request.providerCost(),
                request.currency(), request.routePriority(), request.status(), request.version(),
                request.reason().strip(), requiredOperator.id(), httpRequest.getRemoteAddr(),
                MDC.get("requestId"))));
    }

    @PatchMapping("/skus/{skuId}/provider-mappings/{mappingId}/status")
    public ApiResponse<ProviderMappingItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long skuId,
            @PathVariable @Positive Long mappingId,
            @Valid @RequestBody ProviderMappingStatusRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser requiredOperator = requireOperator(operator);
        return ApiResponse.success(mappingService.changeStatus(
                new ChangeProviderMappingStatusCommand(
                        skuId, mappingId, request.status(), request.version(),
                        request.reason().strip(), requiredOperator.id(), httpRequest.getRemoteAddr(),
                        MDC.get("requestId"))));
    }

    @GetMapping("/providers/{providerCode}/catalog/countries")
    public ResponseEntity<ApiResponse<List<ProviderCatalogCountry>>> catalogCountries(
            @PathVariable
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,63}") String providerCode) {
        return noStore(ApiResponse.success(mappingService.catalogCountries(providerCode)));
    }

    @GetMapping("/providers/{providerCode}/catalog/services")
    public ResponseEntity<ApiResponse<List<ProviderCatalogServiceItem>>> catalogServices(
            @PathVariable
            @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9_-]{0,63}") String providerCode,
            @RequestParam @NotBlank @Size(max = 64) String country,
            @RequestParam(required = false) @Size(max = 128) String service,
            @RequestParam(required = false) @Size(max = 16) String language) {
        return noStore(ApiResponse.success(mappingService.catalogServices(
                providerCode, country, service, language)));
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(ApiResponse<T> response) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
