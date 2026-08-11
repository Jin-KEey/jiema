package com.apistation.product.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.application.ChangeServiceStatusCommand;
import com.apistation.product.internal.application.CreateServiceCommand;
import com.apistation.product.internal.application.DeleteServiceCommand;
import com.apistation.product.internal.application.ServiceItem;
import com.apistation.product.internal.application.ServiceManagementService;
import com.apistation.product.internal.application.ServicePage;
import com.apistation.product.internal.application.ServiceQuery;
import com.apistation.product.internal.application.ServiceQueryService;
import com.apistation.product.internal.application.UpdateServiceCommand;
import com.apistation.product.internal.application.RestoreServiceCommand;
import com.apistation.product.internal.application.PurgeServiceCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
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
@RequestMapping("/admin-api/services")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminServiceController {

    private final ServiceManagementService serviceManagementService;
    private final ServiceQueryService serviceQueryService;

    public AdminServiceController(
            ServiceManagementService serviceManagementService,
            ServiceQueryService serviceQueryService) {
        this.serviceManagementService = serviceManagementService;
        this.serviceQueryService = serviceQueryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ServiceItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody ServiceCreateRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        ServiceItem item = serviceManagementService.create(new CreateServiceCommand(
                request.serviceCode(),
                request.serviceName(),
                request.platformName(),
                request.description(),
                request.iconUrl(),
                request.sortNo(),
                request.status(),
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(item));
    }

    @GetMapping("/{serviceId}")
    public ApiResponse<ServiceItem> get(@PathVariable @Positive Long serviceId) {
        return ApiResponse.success(serviceQueryService.get(serviceId));
    }

    @GetMapping
    public ApiResponse<ServicePage> search(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(serviceQueryService.search(new ServiceQuery(
                keyword,
                parseStatus(status),
                page,
                size)));
    }

    @GetMapping("/recycle-bin")
    public ApiResponse<ServicePage> recycleBin(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(serviceQueryService.searchDeleted(new ServiceQuery(
                keyword, null, page, size)));
    }

    @PutMapping("/{serviceId}")
    public ApiResponse<ServiceItem> update(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long serviceId,
            @Valid @RequestBody ServiceUpdateRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(serviceManagementService.update(new UpdateServiceCommand(
                serviceId,
                request.serviceCode(),
                request.serviceName(),
                request.platformName(),
                request.description(),
                request.iconUrl(),
                request.sortNo(),
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @PatchMapping("/{serviceId}/status")
    public ApiResponse<ServiceItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long serviceId,
            @Valid @RequestBody ServiceStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(serviceManagementService.changeStatus(new ChangeServiceStatusCommand(
                serviceId,
                request.status(),
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @DeleteMapping("/{serviceId}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long serviceId,
            @RequestParam @PositiveOrZero long version,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        serviceManagementService.delete(new DeleteServiceCommand(
                serviceId,
                version,
                AdminProductRequestContext.AUTOMATIC_AUDIT_REASON,
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ApiResponse.success(null);
    }

    @PostMapping("/{serviceId}/restore")
    public ApiResponse<ServiceItem> restore(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long serviceId,
            @Valid @RequestBody EntityRestoreRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(serviceManagementService.restore(new RestoreServiceCommand(
                serviceId,
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @DeleteMapping("/{serviceId}/purge")
    public ApiResponse<Void> purge(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long serviceId,
            @RequestParam @PositiveOrZero long version,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        serviceManagementService.purge(new PurgeServiceCommand(
                serviceId,
                version,
                AdminProductRequestContext.AUTOMATIC_AUDIT_REASON,
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ApiResponse.success(null);
    }

    private static ServiceStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return ServiceStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ProductErrorCode.INVALID_SERVICE_QUERY);
        }
    }
}
