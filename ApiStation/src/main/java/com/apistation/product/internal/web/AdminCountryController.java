package com.apistation.product.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.product.api.ProductErrorCode;
import com.apistation.product.api.CountryStatus;
import com.apistation.product.internal.application.ChangeCountryStatusCommand;
import com.apistation.product.internal.application.CountryItem;
import com.apistation.product.internal.application.CountryManagementService;
import com.apistation.product.internal.application.CountryPage;
import com.apistation.product.internal.application.CountryQuery;
import com.apistation.product.internal.application.CountryQueryService;
import com.apistation.product.internal.application.CreateCountryCommand;
import com.apistation.product.internal.application.DeleteCountryCommand;
import com.apistation.product.internal.application.UpdateCountryCommand;
import com.apistation.product.internal.application.RestoreCountryCommand;
import com.apistation.product.internal.application.PurgeCountryCommand;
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
@RequestMapping("/admin-api/countries")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminCountryController {

    private final CountryManagementService countryManagementService;
    private final CountryQueryService countryQueryService;

    public AdminCountryController(
            CountryManagementService countryManagementService,
            CountryQueryService countryQueryService) {
        this.countryManagementService = countryManagementService;
        this.countryQueryService = countryQueryService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<CountryItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody CountryCreateRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        CountryItem item = countryManagementService.create(new CreateCountryCommand(
                request.countryCode(),
                request.dialCode(),
                request.nameCn(),
                request.nameEn(),
                request.iconUrl(),
                request.sortNo(),
                request.status(),
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(item));
    }

    @GetMapping("/{countryId}")
    public ApiResponse<CountryItem> get(@PathVariable @Positive Long countryId) {
        return ApiResponse.success(countryQueryService.get(countryId));
    }

    @GetMapping
    public ApiResponse<CountryPage> search(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(countryQueryService.search(new CountryQuery(
                keyword,
                parseStatus(status),
                page,
                size)));
    }

    @GetMapping("/recycle-bin")
    public ApiResponse<CountryPage> recycleBin(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(countryQueryService.searchDeleted(new CountryQuery(
                keyword, null, page, size)));
    }

    @PutMapping("/{countryId}")
    public ApiResponse<CountryItem> update(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long countryId,
            @Valid @RequestBody CountryUpdateRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(countryManagementService.update(new UpdateCountryCommand(
                countryId,
                request.countryCode(),
                request.dialCode(),
                request.nameCn(),
                request.nameEn(),
                request.iconUrl(),
                request.sortNo(),
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @PatchMapping("/{countryId}/status")
    public ApiResponse<CountryItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long countryId,
            @Valid @RequestBody CountryStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(countryManagementService.changeStatus(new ChangeCountryStatusCommand(
                countryId,
                request.status(),
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @DeleteMapping("/{countryId}")
    public ApiResponse<Void> delete(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long countryId,
            @RequestParam @PositiveOrZero long version,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        countryManagementService.delete(new DeleteCountryCommand(
                countryId,
                version,
                AdminProductRequestContext.AUTOMATIC_AUDIT_REASON,
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ApiResponse.success(null);
    }

    @PostMapping("/{countryId}/restore")
    public ApiResponse<CountryItem> restore(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long countryId,
            @Valid @RequestBody EntityRestoreRequest request,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        return ApiResponse.success(countryManagementService.restore(new RestoreCountryCommand(
                countryId,
                request.version(),
                AdminProductRequestContext.auditReason(request.reason()),
                context.operatorId(),
                context.clientIp(),
                context.traceId())));
    }

    @DeleteMapping("/{countryId}/purge")
    public ApiResponse<Void> purge(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long countryId,
            @RequestParam @PositiveOrZero long version,
            HttpServletRequest httpRequest) {
        AdminProductRequestContext context = AdminProductRequestContext.from(operator, httpRequest);
        countryManagementService.purge(new PurgeCountryCommand(
                countryId,
                version,
                AdminProductRequestContext.AUTOMATIC_AUDIT_REASON,
                context.operatorId(),
                context.clientIp(),
                context.traceId()));
        return ApiResponse.success(null);
    }

    private static CountryStatus parseStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return CountryStatus.valueOf(status.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ProductErrorCode.INVALID_COUNTRY_QUERY);
        }
    }
}
