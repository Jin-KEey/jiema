package com.apistation.risk.internal.web;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.AuthenticatedUser;
import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.response.ApiResponse;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskEventStatus;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.application.ChangeRiskRuleStatusCommand;
import com.apistation.risk.internal.application.ChangeRiskEventStatusCommand;
import com.apistation.risk.internal.application.CreateRiskBlacklistRuleCommand;
import com.apistation.risk.internal.application.CreateRiskRateLimitRuleCommand;
import com.apistation.risk.internal.application.RiskBlacklistManagementService;
import com.apistation.risk.internal.application.RiskBlacklistQueryService;
import com.apistation.risk.internal.application.RiskBlacklistRuleItem;
import com.apistation.risk.internal.application.RiskBlacklistRulePage;
import com.apistation.risk.internal.application.RiskEventItem;
import com.apistation.risk.internal.application.RiskEventManagementService;
import com.apistation.risk.internal.application.RiskEventPage;
import com.apistation.risk.internal.application.RiskEventQuery;
import com.apistation.risk.internal.application.RiskEventQueryService;
import com.apistation.risk.internal.application.RiskRateLimitRuleItem;
import com.apistation.risk.internal.application.RiskRuleManagementService;
import com.apistation.risk.internal.application.RiskRulePage;
import com.apistation.risk.internal.application.RiskRuleQuery;
import com.apistation.risk.internal.application.RiskRuleQueryService;
import com.apistation.risk.internal.application.UpdateRiskRateLimitRuleCommand;
import com.apistation.risk.internal.application.UpdateRiskBlacklistRuleCommand;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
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

import java.util.Locale;

@Validated
@RestController
@RequestMapping("/admin-api/risk")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@PreAuthorize("hasRole('ADMIN')")
public class AdminRiskController {

    private final RiskRuleManagementService managementService;
    private final RiskRuleQueryService ruleQueryService;
    private final RiskBlacklistManagementService blacklistManagementService;
    private final RiskBlacklistQueryService blacklistQueryService;
    private final RiskEventQueryService eventQueryService;
    private final RiskEventManagementService eventManagementService;

    public AdminRiskController(
            RiskRuleManagementService managementService,
            RiskRuleQueryService ruleQueryService,
            RiskBlacklistManagementService blacklistManagementService,
            RiskBlacklistQueryService blacklistQueryService,
            RiskEventQueryService eventQueryService,
            RiskEventManagementService eventManagementService) {
        this.managementService = managementService;
        this.ruleQueryService = ruleQueryService;
        this.blacklistManagementService = blacklistManagementService;
        this.blacklistQueryService = blacklistQueryService;
        this.eventQueryService = eventQueryService;
        this.eventManagementService = eventManagementService;
    }

    @PostMapping("/rate-limit-rules")
    public ResponseEntity<ApiResponse<RiskRateLimitRuleItem>> create(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody RiskRateLimitRuleCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        RiskRateLimitRuleItem item = managementService.create(new CreateRiskRateLimitRuleCommand(
                request.ruleCode(), request.ruleName(), request.scope(), request.priority(),
                request.httpMethod(), request.pathPattern(), request.limit(), request.windowSeconds(),
                request.riskLevel(), request.status(), required.id(), httpRequest.getRemoteAddr(),
                MDC.get("requestId")));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(item));
    }

    @GetMapping("/rate-limit-rules/{ruleId}")
    public ApiResponse<RiskRateLimitRuleItem> get(@PathVariable @Positive Long ruleId) {
        return ApiResponse.success(ruleQueryService.get(ruleId));
    }

    @GetMapping("/rate-limit-rules")
    public ApiResponse<RiskRulePage> searchRules(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String scope,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(ruleQueryService.search(new RiskRuleQuery(
                keyword, parseScope(scope), parseRuleStatus(status), page, size)));
    }

    @PutMapping("/rate-limit-rules/{ruleId}")
    public ApiResponse<RiskRateLimitRuleItem> update(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long ruleId,
            @Valid @RequestBody RiskRateLimitRuleUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        return ApiResponse.success(managementService.update(new UpdateRiskRateLimitRuleCommand(
                ruleId, request.ruleName(), request.scope(), request.priority(),
                request.httpMethod(), request.pathPattern(), request.limit(), request.windowSeconds(),
                request.riskLevel(), request.version(), request.reason().strip(), required.id(),
                httpRequest.getRemoteAddr(), MDC.get("requestId"))));
    }

    @PatchMapping("/rate-limit-rules/{ruleId}/status")
    public ApiResponse<RiskRateLimitRuleItem> changeStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long ruleId,
            @Valid @RequestBody RiskRuleStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        return ApiResponse.success(managementService.changeStatus(new ChangeRiskRuleStatusCommand(
                ruleId, request.status(), request.version(), request.reason().strip(), required.id(),
                httpRequest.getRemoteAddr(), MDC.get("requestId"))));
    }

    @PostMapping("/blacklist-rules")
    public ResponseEntity<ApiResponse<RiskBlacklistRuleItem>> createBlacklist(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @Valid @RequestBody RiskBlacklistRuleCreateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        RiskBlacklistRuleItem item = blacklistManagementService.create(
                new CreateRiskBlacklistRuleCommand(
                        request.ruleCode(), request.ruleName(), request.scope(), request.priority(),
                        request.subjectValue(), request.httpMethod(), request.pathPattern(),
                        request.riskLevel(), request.status(), required.id(),
                        httpRequest.getRemoteAddr(), MDC.get("requestId")));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(item));
    }

    @GetMapping("/blacklist-rules/{ruleId}")
    public ApiResponse<RiskBlacklistRuleItem> getBlacklist(@PathVariable @Positive Long ruleId) {
        return ApiResponse.success(blacklistQueryService.get(ruleId));
    }

    @GetMapping("/blacklist-rules")
    public ApiResponse<RiskBlacklistRulePage> searchBlacklists(
            @RequestParam(required = false) @Size(max = 128) String keyword,
            @RequestParam(required = false) @Size(max = 32) String scope,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(blacklistQueryService.search(new RiskRuleQuery(
                keyword, parseScope(scope), parseRuleStatus(status), page, size)));
    }

    @PutMapping("/blacklist-rules/{ruleId}")
    public ApiResponse<RiskBlacklistRuleItem> updateBlacklist(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long ruleId,
            @Valid @RequestBody RiskBlacklistRuleUpdateRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        return ApiResponse.success(blacklistManagementService.update(
                new UpdateRiskBlacklistRuleCommand(
                        ruleId, request.ruleName(), request.scope(), request.priority(),
                        request.subjectValue(), request.httpMethod(), request.pathPattern(),
                        request.riskLevel(), request.version(), request.reason().strip(), required.id(),
                        httpRequest.getRemoteAddr(), MDC.get("requestId"))));
    }

    @PatchMapping("/blacklist-rules/{ruleId}/status")
    public ApiResponse<RiskBlacklistRuleItem> changeBlacklistStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Positive Long ruleId,
            @Valid @RequestBody RiskRuleStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        return ApiResponse.success(blacklistManagementService.changeStatus(
                new ChangeRiskRuleStatusCommand(
                        ruleId, request.status(), request.version(), request.reason().strip(),
                        required.id(), httpRequest.getRemoteAddr(), MDC.get("requestId"))));
    }

    @GetMapping("/events")
    public ApiResponse<RiskEventPage> searchEvents(
            @RequestParam(required = false) @Positive Long ruleId,
            @RequestParam(required = false) @Positive Long userId,
            @RequestParam(required = false) @Size(max = 64) String clientIp,
            @RequestParam(required = false) @Size(max = 32) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(eventQueryService.search(new RiskEventQuery(
                ruleId, userId, clientIp, parseEventStatus(status), page, size)));
    }

    @PatchMapping("/events/{eventNo}/status")
    public ApiResponse<RiskEventItem> changeEventStatus(
            @AuthenticationPrincipal AuthenticatedUser operator,
            @PathVariable @Pattern(regexp = "^RE[A-F0-9]{32}$") String eventNo,
            @Valid @RequestBody RiskEventStatusChangeRequest request,
            HttpServletRequest httpRequest) {
        AuthenticatedUser required = requireOperator(operator);
        return ApiResponse.success(eventManagementService.changeStatus(
                new ChangeRiskEventStatusCommand(
                        eventNo, request.status(), request.remark().strip(), required.id(),
                        httpRequest.getRemoteAddr(), MDC.get("requestId"))));
    }

    private static AuthenticatedUser requireOperator(AuthenticatedUser operator) {
        if (operator == null) {
            throw new BusinessException(AuthErrorCode.AUTHENTICATION_REQUIRED);
        }
        return operator;
    }

    private static RiskRuleScope parseScope(String value) {
        return parse(value, RiskRuleScope.class);
    }

    private static RiskRuleStatus parseRuleStatus(String value) {
        return parse(value, RiskRuleStatus.class);
    }

    private static RiskEventStatus parseEventStatus(String value) {
        return parse(value, RiskEventStatus.class);
    }

    private static <T extends Enum<T>> T parse(String value, Class<T> type) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_QUERY);
        }
    }
}
