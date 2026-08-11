package com.apistation.identity.internal.web;

import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.identity.internal.application.IdentityImportResult;
import com.apistation.identity.internal.application.IdentityInventoryPage;
import com.apistation.identity.internal.application.IdentityInventoryService;
import com.apistation.identity.internal.application.IdentityInventoryItem;
import com.apistation.identity.internal.application.IdentityProductView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/admin-api/identity")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "apistation.identity", name = "enabled", havingValue = "true")
@Validated
@PreAuthorize("hasRole('ADMIN')")
public class AdminIdentityController {
    private static final String AUTOMATIC_DELETE_REASON = "管理员删除未使用身份库存（系统自动记录）";

    private final IdentityInventoryService service;
    public AdminIdentityController(IdentityInventoryService service) { this.service = service; }

    @GetMapping("/inventory")
    public ResponseEntity<ApiResponse<IdentityInventoryPage>> inventory(@RequestParam(required = false) Boolean used, @RequestParam(defaultValue = "0") @Min(0) int page, @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) { return noStore(ApiResponse.success(service.search(used, page, size))); }

    @PostMapping("/inventory")
    public ResponseEntity<ApiResponse<IdentityInventoryItem>> createInventory(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody IdentityInventoryCreateRequest body,
            HttpServletRequest request) {
        return noStore(
                HttpStatus.CREATED,
                ApiResponse.success(service.addManual(
                        body.name(),
                        body.identityNumber(),
                        operator.id(),
                        request.getRemoteAddr(),
                        MDC.get("requestId"))));
    }

    @DeleteMapping("/inventory/{inventoryId}")
    public ResponseEntity<ApiResponse<Void>> deleteInventory(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Min(1) Long inventoryId,
            HttpServletRequest request) {
        service.deleteUnused(
                inventoryId,
                AUTOMATIC_DELETE_REASON,
                operator.id(),
                request.getRemoteAddr(),
                MDC.get("requestId"));
        return noStore(ApiResponse.success(null));
    }

    @PostMapping(value = "/inventory/import", consumes = "multipart/form-data")
    public ResponseEntity<ApiResponse<IdentityImportResult>> importInventory(@AuthenticationPrincipal AuthenticatedUser operator, @RequestPart("file") MultipartFile file, HttpServletRequest request) throws Exception {
        if (file == null || file.isEmpty() || file.getSize() > 10 * 1024 * 1024) throw new com.apistation.common.api.error.BusinessException(com.apistation.identity.api.IdentityErrorCode.IMPORT_TOO_LARGE);
        return noStore(HttpStatus.CREATED, ApiResponse.success(service.importExcel(file.getBytes(), file.getOriginalFilename(), operator.id(), request.getRemoteAddr(), MDC.get("requestId"))));
    }

    @GetMapping("/product-config")
    public ResponseEntity<ApiResponse<IdentityProductView>> config() { return noStore(ApiResponse.success(service.product())); }

    @PutMapping("/product-config")
    public ResponseEntity<ApiResponse<IdentityProductView>> update(@AuthenticationPrincipal AuthenticatedUser operator, @Valid @RequestBody IdentityPriceUpdateRequest body, HttpServletRequest request) { return noStore(ApiResponse.success(service.updatePrice(body.price(), body.version(), body.reason(), operator.id(), request.getRemoteAddr(), MDC.get("requestId")))); }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(ApiResponse<T> body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
    private static <T> ResponseEntity<ApiResponse<T>> noStore(HttpStatus status, ApiResponse<T> body) { return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body); }
}
