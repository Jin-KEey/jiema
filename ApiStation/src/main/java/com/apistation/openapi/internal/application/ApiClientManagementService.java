package com.apistation.openapi.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.domain.ApiClientCredentialIssuer;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelist;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import com.apistation.openapi.internal.domain.IssuedApiClientCredential;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
@ConditionalOnProperty(
        prefix = "apistation.openapi.client-secret-protection",
        name = "enabled",
        havingValue = "true")
public class ApiClientManagementService {

    private static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 60;
    private static final String OPERATOR_TYPE = "USER";
    private static final String MODULE = "OPENAPI";
    private static final String TARGET_TYPE = "API_CLIENT";

    private final ApiClientCredentialIssuer credentialIssuer;
    private final ApiClientTransaction transaction;
    private final OperationAuditWriter auditWriter;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;

    public ApiClientManagementService(
            ApiClientCredentialIssuer credentialIssuer,
            ApiClientTransaction transaction,
            OperationAuditWriter auditWriter,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        this.credentialIssuer = credentialIssuer;
        this.transaction = transaction;
        this.auditWriter = auditWriter;
        this.ipWhitelistCodec = ipWhitelistCodec;
    }

    public ApiClientSecretIssueResult create(CreateApiClientCommand command) {
        LocalDateTime now = LocalDateTime.now();
        String clientName = normalizeClientName(command.clientName());
        int rateLimit = command.rateLimitPerMinute() == null
                ? DEFAULT_RATE_LIMIT_PER_MINUTE
                : command.rateLimitPerMinute();
        validateUserId(command.userId());
        validateRateLimit(rateLimit);
        validateFuture(command.expiresAt(), now);
        IssuedApiClientCredential issued = credentialIssuer.issueForNewClient(command.userId());
        CreateApiClientCommand normalized = new CreateApiClientCommand(
                command.userId(),
                clientName,
                rateLimit,
                command.expiresAt(),
                command.clientIp(),
                command.traceId());
        try {
            ApiClientItem client = transaction.create(normalized, issued, now);
            return new ApiClientSecretIssueResult(client, issued.clientSecret());
        } catch (BusinessException exception) {
            auditFailure(
                    ApiClientTransaction.API_CLIENT_CREATE,
                    issued.clientId(),
                    normalized.userId(),
                    normalized.clientIp(),
                    normalized.traceId(),
                    Map.of("clientName", normalized.clientName()),
                    exception);
            throw exception;
        }
    }

    public ApiClientSecretIssueResult resetSecret(ResetApiClientSecretCommand command) {
        LocalDateTime now = LocalDateTime.now();
        validateUserId(command.userId());
        String clientId = normalizeClientId(command.clientId());
        validateVersion(command.version());
        String reason = normalizeReason(command.reason());
        validateFuture(command.expiresAt(), now);
        IssuedApiClientCredential issued = credentialIssuer.issueForExistingClient(
                command.userId(), clientId);
        ResetApiClientSecretCommand normalized = new ResetApiClientSecretCommand(
                command.userId(),
                clientId,
                command.version(),
                command.expiresAt(),
                reason,
                command.clientIp(),
                command.traceId());
        try {
            ApiClientItem client = transaction.resetSecret(normalized, issued, now);
            return new ApiClientSecretIssueResult(client, issued.clientSecret());
        } catch (BusinessException exception) {
            auditFailure(
                    ApiClientTransaction.API_CLIENT_SECRET_RESET,
                    clientId,
                    normalized.userId(),
                    normalized.clientIp(),
                    normalized.traceId(),
                    Map.of("reason", normalized.reason()),
                    exception);
            throw exception;
        }
    }

    public ApiClientItem disable(DisableApiClientCommand command) {
        validateUserId(command.userId());
        validateVersion(command.version());
        DisableApiClientCommand normalized = new DisableApiClientCommand(
                command.userId(),
                normalizeClientId(command.clientId()),
                command.version(),
                normalizeReason(command.reason()),
                command.clientIp(),
                command.traceId());
        try {
            return transaction.disable(normalized, LocalDateTime.now());
        } catch (BusinessException exception) {
            auditFailure(
                    ApiClientTransaction.API_CLIENT_DISABLE,
                    normalized.clientId(),
                    normalized.userId(),
                    normalized.clientIp(),
                    normalized.traceId(),
                    Map.of("reason", normalized.reason()),
                    exception);
            throw exception;
        }
    }

    public ApiClientItem updateIpWhitelist(UpdateApiClientIpWhitelistCommand command) {
        validateUserId(command.userId());
        validateVersion(command.version());
        ApiClientIpWhitelist whitelist;
        try {
            whitelist = ApiClientIpWhitelist.of(command.ipWhitelist());
        } catch (RuntimeException exception) {
            throw invalidRequest();
        }
        UpdateApiClientIpWhitelistCommand normalized = new UpdateApiClientIpWhitelistCommand(
                command.userId(),
                normalizeClientId(command.clientId()),
                command.version(),
                whitelist.entries(),
                normalizeReason(command.reason()),
                command.clientIp(),
                command.traceId());
        try {
            return transaction.updateIpWhitelist(
                    normalized,
                    whitelist,
                    ipWhitelistCodec.encode(whitelist),
                    LocalDateTime.now());
        } catch (BusinessException exception) {
            auditFailure(
                    ApiClientTransaction.API_CLIENT_IP_WHITELIST_UPDATE,
                    normalized.clientId(),
                    normalized.userId(),
                    normalized.clientIp(),
                    normalized.traceId(),
                    Map.of(
                            "reason", normalized.reason(),
                            "entryCount", Integer.toString(normalized.ipWhitelist().size())),
                    exception);
            throw exception;
        }
    }

    private static void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw invalidRequest();
        }
    }

    private static void validateVersion(long version) {
        if (version < 0) {
            throw invalidRequest();
        }
    }

    private static void validateRateLimit(int rateLimit) {
        if (rateLimit < 1 || rateLimit > 10_000) {
            throw invalidRequest();
        }
    }

    private static void validateFuture(LocalDateTime expiresAt, LocalDateTime now) {
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            throw invalidRequest();
        }
    }

    private static String normalizeClientName(String value) {
        if (value == null || value.isBlank()) {
            throw invalidRequest();
        }
        String normalized = value.strip();
        if (normalized.length() > 128) {
            throw invalidRequest();
        }
        return normalized;
    }

    private static String normalizeClientId(String value) {
        if (value == null || value.isBlank()) {
            throw invalidRequest();
        }
        String normalized = value.strip();
        if (normalized.length() < 8 || normalized.length() > 64
                || !normalized.matches("[A-Za-z0-9][A-Za-z0-9_-]+")) {
            throw invalidRequest();
        }
        return normalized;
    }

    private static String normalizeReason(String value) {
        if (value == null || value.isBlank()) {
            throw invalidRequest();
        }
        String normalized = value.strip();
        if (normalized.length() > 255) {
            throw invalidRequest();
        }
        return normalized;
    }

    private static BusinessException invalidRequest() {
        return new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
    }

    private void auditFailure(
            String operation,
            String targetId,
            Long userId,
            String clientIp,
            String traceId,
            Map<String, String> details,
            BusinessException exception) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", exception.errorCode().code());
        auditWriter.recordFailureSafely(new OperationAuditCommand(
                userId,
                OPERATOR_TYPE,
                MODULE,
                operation,
                TARGET_TYPE,
                targetId,
                controlled,
                clientIp,
                traceId));
    }
}
