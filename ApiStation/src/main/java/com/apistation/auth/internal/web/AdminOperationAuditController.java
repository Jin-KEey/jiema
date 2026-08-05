package com.apistation.auth.internal.web;

import com.apistation.auth.internal.application.OperationAuditPage;
import com.apistation.auth.internal.application.OperationAuditQuery;
import com.apistation.auth.internal.application.OperationAuditQueryService;
import com.apistation.common.api.response.ApiResponse;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

@Validated
@RestController
@RequestMapping("/admin-api/audit/operations")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminOperationAuditController {

    private final OperationAuditQueryService operationAuditQueryService;

    public AdminOperationAuditController(OperationAuditQueryService operationAuditQueryService) {
        this.operationAuditQueryService = operationAuditQueryService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<OperationAuditPage> search(
            @RequestParam(required = false) Long operatorId,
            @RequestParam(required = false) @Size(max = 128) String operation,
            @RequestParam(required = false) @Size(max = 32) String result,
            @RequestParam(required = false) @Size(max = 64) String targetType,
            @RequestParam(required = false) @Size(max = 128) String targetId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(operationAuditQueryService.search(new OperationAuditQuery(
                operatorId,
                operation,
                result,
                targetType,
                targetId,
                from,
                to,
                page,
                size)));
    }
}
