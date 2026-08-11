package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.auth.internal.domain.OperationAudit;
import com.apistation.auth.internal.domain.OperationAuditRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class OperationAuditService implements OperationAuditWriter {

    public static final String AUTH_MODULE = "AUTH";
    public static final String USER_STATUS_CHANGE = "USER_STATUS_CHANGE";

    private static final Logger log = LoggerFactory.getLogger(OperationAuditService.class);
    private static final String OPERATOR_TYPE = "ADMIN";
    private static final String TARGET_TYPE = "USER";
    private static final int MAXIMUM_REASON_LENGTH = 255;
    private static final int MAXIMUM_DETAIL_VALUE_LENGTH = 512;
    private static final Map<String, Set<String>> ALLOWED_DETAILS_BY_OPERATION = Map.ofEntries(
            Map.entry(USER_STATUS_CHANGE, Set.of(
                    "previousStatus", "currentStatus", "requestedStatus", "reason", "errorCode")),
            Map.entry(AdminUserManagementService.USER_CREATE, Set.of(
                    "username", "nickname", "currentStatus", "reason", "errorCode")),
            Map.entry(AdminUserManagementService.USER_PROFILE_UPDATE, Set.of(
                    "username", "nickname", "changedFields", "reason", "errorCode")),
            Map.entry(AdminUserManagementService.USER_PASSWORD_RESET, Set.of(
                    "username", "reason", "errorCode")),
            Map.entry("COUNTRY_CREATE", Set.of("countryCode", "nameCn", "currentStatus", "errorCode")),
            Map.entry("COUNTRY_UPDATE", Set.of("countryCode", "nameCn", "changedFields", "reason", "errorCode")),
            Map.entry("COUNTRY_STATUS_CHANGE", Set.of(
                    "countryCode", "previousStatus", "currentStatus", "requestedStatus", "reason", "errorCode")),
            Map.entry("COUNTRY_DELETE", Set.of("countryCode", "previousStatus", "reason", "errorCode")),
            Map.entry("COUNTRY_RESTORE", Set.of("countryCode", "currentStatus", "reason", "errorCode")),
            Map.entry("COUNTRY_PURGE", Set.of("countryCode", "reason", "errorCode")),
            Map.entry("SERVICE_CREATE", Set.of("serviceCode", "serviceName", "currentStatus", "errorCode")),
            Map.entry("SERVICE_UPDATE", Set.of(
                    "serviceCode", "serviceName", "changedFields", "reason", "errorCode")),
            Map.entry("SERVICE_STATUS_CHANGE", Set.of(
                    "serviceCode", "previousStatus", "currentStatus", "requestedStatus", "reason", "errorCode")),
            Map.entry("SERVICE_DELETE", Set.of("serviceCode", "previousStatus", "reason", "errorCode")),
            Map.entry("SERVICE_RESTORE", Set.of("serviceCode", "currentStatus", "reason", "errorCode")),
            Map.entry("SERVICE_PURGE", Set.of("serviceCode", "reason", "errorCode")),
            Map.entry("SKU_CREATE", Set.of(
                    "skuCode", "countryId", "serviceId", "operatorCode", "salePrice", "currency",
                    "currentStatus", "errorCode")),
            Map.entry("SKU_UPDATE", Set.of(
                    "skuCode", "changedFields", "salePrice", "currency", "reason", "errorCode")),
            Map.entry("SKU_STATUS_CHANGE", Set.of(
                    "skuCode", "previousStatus", "currentStatus", "requestedStatus", "reason", "errorCode")),
            Map.entry("SKU_DELETE", Set.of(
                    "skuCode", "previousStatus", "deactivatedProviderMappings",
                    "deactivatedRouteRules", "reason", "errorCode")),
            Map.entry("SKU_RESTORE", Set.of("skuCode", "currentStatus", "reason", "errorCode")),
            Map.entry("SKU_PURGE", Set.of(
                    "skuCode", "deletedProviderMappings", "deletedRouteRules", "reason", "errorCode")),
            Map.entry("WALLET_ACCOUNT_CREATE", Set.of(
                    "userId", "currency", "currentStatus", "errorCode")),
            Map.entry("WALLET_ACCOUNT_STATUS_CHANGE", Set.of(
                    "userId", "currency", "previousStatus", "currentStatus", "requestedStatus",
                    "reason", "errorCode")),
            Map.entry("WALLET_BALANCE_ADJUST", Set.of(
                    "userId", "currency", "operation", "amount", "previousAvailable",
                    "currentAvailable", "reason", "errorCode")),
            Map.entry("API_CLIENT_CREATE", Set.of(
                    "clientId", "clientName", "currentStatus", "rateLimitPerMinute",
                    "expiresAt", "errorCode")),
            Map.entry("API_CLIENT_SECRET_RESET", Set.of(
                    "clientId", "clientName", "previousStatus", "currentStatus",
                    "rateLimitPerMinute", "expiresAt", "reason", "errorCode")),
            Map.entry("API_CLIENT_DISABLE", Set.of(
                    "clientId", "clientName", "previousStatus", "currentStatus",
                    "rateLimitPerMinute", "expiresAt", "reason", "errorCode")),
            Map.entry("API_CLIENT_IP_WHITELIST_UPDATE", Set.of(
                    "clientId", "clientName", "currentStatus", "rateLimitPerMinute",
                    "expiresAt", "previousEntryCount", "currentEntryCount",
                    "entryCount", "reason", "errorCode")),
            Map.entry("ADMIN_API_CLIENT_DISABLE", Set.of(
                    "ownerUserId", "clientName", "previousStatus", "currentStatus",
                    "reason", "errorCode")),
            Map.entry("RISK_RATE_LIMIT_RULE_CREATE", Set.of(
                    "ruleCode", "scope", "httpMethod", "pathPattern", "limit",
                    "windowSeconds", "priority", "currentStatus", "errorCode")),
            Map.entry("RISK_RATE_LIMIT_RULE_UPDATE", Set.of(
                    "ruleCode", "scope", "httpMethod", "pathPattern", "limit",
                    "windowSeconds", "priority", "currentStatus", "reason", "errorCode")),
            Map.entry("RISK_RATE_LIMIT_RULE_STATUS_CHANGE", Set.of(
                    "ruleCode", "scope", "httpMethod", "pathPattern", "limit",
                    "windowSeconds", "priority", "previousStatus", "currentStatus",
                    "requestedStatus", "reason", "errorCode")),
            Map.entry("RISK_BLACKLIST_RULE_CREATE", Set.of(
                    "ruleCode", "scope", "subjectHash", "httpMethod", "pathPattern",
                    "priority", "riskLevel", "currentStatus", "errorCode")),
            Map.entry("RISK_BLACKLIST_RULE_UPDATE", Set.of(
                    "ruleCode", "scope", "subjectHash", "httpMethod", "pathPattern",
                    "priority", "riskLevel", "currentStatus", "reason", "errorCode")),
            Map.entry("RISK_BLACKLIST_RULE_STATUS_CHANGE", Set.of(
                    "ruleCode", "scope", "subjectHash", "httpMethod", "pathPattern",
                    "priority", "riskLevel", "previousStatus", "currentStatus",
                    "requestedStatus", "reason", "errorCode")),
            Map.entry("RISK_EVENT_HANDLE", Set.of(
                    "eventNo", "previousStatus", "currentStatus", "requestedStatus",
                    "remark", "errorCode")),
            Map.entry("RISK_EVENT_IGNORE", Set.of(
                    "eventNo", "previousStatus", "currentStatus", "requestedStatus",
                    "remark", "errorCode")),
            Map.entry("PROVIDER_RECONCILIATION_READ", Set.of(
                    "providerCode", "language", "page", "localLimit", "errorCode")),
            Map.entry("IDENTITY_IMPORT", Set.of("imported", "skipped", "invalid", "errorCode")),
            Map.entry("IDENTITY_INVENTORY_CREATE", Set.of("source", "errorCode")),
            Map.entry("IDENTITY_INVENTORY_DELETE", Set.of("reason", "errorCode")),
            Map.entry("IDENTITY_PRICE_UPDATE", Set.of("price", "reason", "errorCode")),
            Map.entry("IDENTITY_PURCHASE", Set.of("price", "currency", "errorCode")));
    private static final Pattern SENSITIVE_ASSIGNMENT = Pattern.compile(
            "(?i)\\b(password|passwd|pwd|token|secret|authorization|api[_-]?key)\\s*[:=]\\s*(\\\"[^\\\"]*\\\"|'[^']*'|bearer\\s+[^\\s,;]+|[^\\s,;]+)");

    private final OperationAuditRepository operationAuditRepository;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate failureAuditTransaction;

    public OperationAuditService(
            OperationAuditRepository operationAuditRepository,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.operationAuditRepository = operationAuditRepository;
        this.objectMapper = objectMapper;
        this.failureAuditTransaction = new TransactionTemplate(transactionManager);
        this.failureAuditTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void recordUserStatusChangeSuccess(
            ChangeUserStatusCommand command,
            String previousStatus,
            String currentStatus) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("previousStatus", previousStatus);
        details.put("currentStatus", currentStatus);
        details.put("reason", command.reason());
        recordSuccess(new OperationAuditCommand(
                command.operatorId(),
                OPERATOR_TYPE,
                AUTH_MODULE,
                USER_STATUS_CHANGE,
                TARGET_TYPE,
                command.targetUserId().toString(),
                details,
                command.clientIp(),
                command.traceId()));
    }

    public void recordUserStatusChangeFailure(
            ChangeUserStatusCommand command,
            String previousStatus,
            AuthErrorCode errorCode) {
        Map<String, String> details = new LinkedHashMap<>();
        if (previousStatus != null) {
            details.put("previousStatus", previousStatus);
        }
        details.put("requestedStatus", command.targetStatus().name());
        details.put("reason", command.reason());
        details.put("errorCode", errorCode.code());
        recordFailureSafely(new OperationAuditCommand(
                command.operatorId(),
                OPERATOR_TYPE,
                AUTH_MODULE,
                USER_STATUS_CHANGE,
                TARGET_TYPE,
                command.targetUserId().toString(),
                details,
                command.clientIp(),
                command.traceId()));
    }

    @Override
    public void recordSuccess(OperationAuditCommand command) {
        operationAuditRepository.save(createAudit(command, "SUCCESS"));
    }

    @Override
    public void recordFailureSafely(OperationAuditCommand command) {
        try {
            failureAuditTransaction.executeWithoutResult(status ->
                    operationAuditRepository.save(createAudit(command, "FAILED")));
        } catch (RuntimeException exception) {
            log.warn(
                    "operation_audit_write_failed operator_id={} module={} operation={} target_id={}",
                    command.operatorId(),
                    command.module(),
                    command.operation(),
                    command.targetId());
        }
    }

    private OperationAudit createAudit(OperationAuditCommand command, String result) {
        return OperationAudit.create(
                command.operatorId(),
                limit(command.operatorType(), 32),
                limit(command.module(), 64),
                limit(command.operation(), 128),
                limit(command.targetType(), 64),
                limit(command.targetId(), 128),
                result,
                encodeDetails(controlDetails(command.operation(), command.details())),
                limit(command.clientIp(), 64),
                limit(command.traceId(), 64));
    }

    private Map<String, String> controlDetails(String operation, Map<String, String> details) {
        Set<String> allowedFields = ALLOWED_DETAILS_BY_OPERATION.getOrDefault(operation, Set.of());
        Map<String, String> controlled = new LinkedHashMap<>();
        details.forEach((key, value) -> {
            if (allowedFields.contains(key) && value != null) {
                controlled.put(key, "reason".equals(key) || "remark".equals(key)
                        ? sanitizeReason(value)
                        : limit(value, MAXIMUM_DETAIL_VALUE_LENGTH));
            }
        });
        return controlled;
    }

    private String encodeDetails(Map<String, String> details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to serialize controlled operation audit details", exception);
        }
    }

    static String sanitizeReason(String reason) {
        String normalized = reason == null
                ? ""
                : reason.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        String redacted = SENSITIVE_ASSIGNMENT.matcher(normalized).replaceAll("$1=[REDACTED]");
        return limit(redacted, MAXIMUM_REASON_LENGTH);
    }

    private static String limit(String value, int maximumLength) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        int codePointCount = stripped.codePointCount(0, stripped.length());
        if (codePointCount <= maximumLength) {
            return stripped;
        }
        return stripped.substring(0, stripped.offsetByCodePoints(0, maximumLength));
    }
}
