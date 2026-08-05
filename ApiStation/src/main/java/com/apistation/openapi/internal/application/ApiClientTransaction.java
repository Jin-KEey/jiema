package com.apistation.openapi.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelist;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import com.apistation.openapi.internal.domain.ApiClientRepository;
import com.apistation.openapi.internal.domain.IssuedApiClientCredential;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
class ApiClientTransaction {

    static final String API_CLIENT_CREATE = "API_CLIENT_CREATE";
    static final String API_CLIENT_SECRET_RESET = "API_CLIENT_SECRET_RESET";
    static final String API_CLIENT_DISABLE = "API_CLIENT_DISABLE";
    static final String API_CLIENT_IP_WHITELIST_UPDATE = "API_CLIENT_IP_WHITELIST_UPDATE";

    private static final Logger log = LoggerFactory.getLogger(ApiClientTransaction.class);
    private static final String OPERATOR_TYPE = "USER";
    private static final String MODULE = "OPENAPI";
    private static final String TARGET_TYPE = "API_CLIENT";

    private final ApiClientRepository repository;
    private final OperationAuditWriter auditWriter;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;

    ApiClientTransaction(
            ApiClientRepository repository,
            OperationAuditWriter auditWriter,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        this.repository = repository;
        this.auditWriter = auditWriter;
        this.ipWhitelistCodec = ipWhitelistCodec;
    }

    @Transactional
    public ApiClientItem create(
            CreateApiClientCommand command,
            IssuedApiClientCredential issued,
            LocalDateTime now) {
        ApiClient client = ApiClient.create(
                issued.clientId(),
                command.userId(),
                command.clientName(),
                issued.material(),
                command.rateLimitPerMinute(),
                command.expiresAt(),
                now);
        try {
            repository.save(client);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }
        recordSuccess(
                API_CLIENT_CREATE,
                client.clientId(),
                command.userId(),
                command.clientIp(),
                command.traceId(),
                baseDetails(client, now));
        log.info("api_client_created user_id={} client_id={}", command.userId(), client.clientId());
        return item(client, now);
    }

    @Transactional
    public ApiClientItem resetSecret(
            ResetApiClientSecretCommand command,
            IssuedApiClientCredential issued,
            LocalDateTime now) {
        ApiClient client = requireOwned(command.userId(), command.clientId());
        verifyVersion(client, command.version());
        ApiClientStatus previousStatus = client.effectiveStatus(now);
        try {
            client.resetSecret(issued.material(), command.expiresAt(), now);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
        try {
            repository.save(client);
        } catch (ConcurrencyFailureException exception) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }
        Map<String, String> details = baseDetails(client, now);
        details.put("previousStatus", previousStatus.name());
        details.put("reason", command.reason());
        recordSuccess(
                API_CLIENT_SECRET_RESET,
                client.clientId(),
                command.userId(),
                command.clientIp(),
                command.traceId(),
                details);
        log.info("api_client_secret_reset user_id={} client_id={} previous_status={}",
                command.userId(), client.clientId(), previousStatus);
        return item(client, now);
    }

    @Transactional
    public ApiClientItem disable(DisableApiClientCommand command, LocalDateTime now) {
        ApiClient client = requireOwned(command.userId(), command.clientId());
        verifyVersion(client, command.version());
        ApiClientStatus previousStatus = client.effectiveStatus(now);
        if (previousStatus != ApiClientStatus.ACTIVE) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_TRANSITION);
        }
        client.disable(now);
        try {
            repository.save(client);
        } catch (ConcurrencyFailureException exception) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }
        Map<String, String> details = baseDetails(client, now);
        details.put("previousStatus", previousStatus.name());
        details.put("reason", command.reason());
        recordSuccess(
                API_CLIENT_DISABLE,
                client.clientId(),
                command.userId(),
                command.clientIp(),
                command.traceId(),
                details);
        log.info("api_client_disabled user_id={} client_id={}", command.userId(), client.clientId());
        return item(client, now);
    }

    @Transactional
    public ApiClientItem updateIpWhitelist(
            UpdateApiClientIpWhitelistCommand command,
            ApiClientIpWhitelist whitelist,
            String encodedWhitelist,
            LocalDateTime now) {
        ApiClient client = requireOwned(command.userId(), command.clientId());
        verifyVersion(client, command.version());
        int previousEntryCount = ipWhitelistCodec.decode(client.ipWhitelistJson()).entries().size();
        try {
            client.updateIpWhitelist(encodedWhitelist, now);
            repository.save(client);
        } catch (ConcurrencyFailureException exception) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }
        Map<String, String> details = baseDetails(client, now);
        details.put("previousEntryCount", Integer.toString(previousEntryCount));
        details.put("currentEntryCount", Integer.toString(whitelist.entries().size()));
        details.put("reason", command.reason());
        recordSuccess(
                API_CLIENT_IP_WHITELIST_UPDATE,
                client.clientId(),
                command.userId(),
                command.clientIp(),
                command.traceId(),
                details);
        log.info(
                "api_client_ip_whitelist_updated user_id={} client_id={} previous_entry_count={} current_entry_count={}",
                command.userId(),
                client.clientId(),
                previousEntryCount,
                whitelist.entries().size());
        return item(client, now);
    }

    private ApiClientItem item(ApiClient client, LocalDateTime now) {
        return ApiClientItem.from(client, now, ipWhitelistCodec);
    }

    private ApiClient requireOwned(Long userId, String clientId) {
        ApiClient client = repository.findByClientIdAndUserId(clientId, userId).orElse(null);
        if (client == null) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_NOT_FOUND);
        }
        return client;
    }

    private static void verifyVersion(ApiClient client, long requestedVersion) {
        if (client.version() != requestedVersion) {
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }
    }

    private static Map<String, String> baseDetails(ApiClient client, LocalDateTime now) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("clientId", client.clientId());
        details.put("clientName", client.clientName());
        details.put("currentStatus", client.effectiveStatus(now).name());
        details.put("rateLimitPerMinute", Integer.toString(client.rateLimitPerMinute()));
        if (client.expiresAt() != null) {
            details.put("expiresAt", client.expiresAt().toString());
        }
        return details;
    }

    private void recordSuccess(
            String operation,
            String targetId,
            Long userId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        auditWriter.recordSuccess(auditCommand(
                operation, targetId, userId, clientIp, traceId, details));
    }

    private static OperationAuditCommand auditCommand(
            String operation,
            String targetId,
            Long userId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        return new OperationAuditCommand(
                userId,
                OPERATOR_TYPE,
                MODULE,
                operation,
                TARGET_TYPE,
                targetId,
                details,
                clientIp,
                traceId);
    }
}
