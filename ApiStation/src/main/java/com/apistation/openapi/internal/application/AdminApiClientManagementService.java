package com.apistation.openapi.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import com.apistation.openapi.internal.domain.ApiClientRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AdminApiClientManagementService {

    public static final String ADMIN_API_CLIENT_DISABLE = "ADMIN_API_CLIENT_DISABLE";

    private static final Logger log = LoggerFactory.getLogger(AdminApiClientManagementService.class);
    private static final String MODULE = "OPENAPI";
    private static final String TARGET_TYPE = "API_CLIENT";

    private final ApiClientRepository repository;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;
    private final OperationAuditWriter auditWriter;

    public AdminApiClientManagementService(
            ApiClientRepository repository,
            ApiClientIpWhitelistCodec ipWhitelistCodec,
            OperationAuditWriter auditWriter) {
        this.repository = repository;
        this.ipWhitelistCodec = ipWhitelistCodec;
        this.auditWriter = auditWriter;
    }

    @Transactional
    public AdminApiClientItem disable(AdminDisableApiClientCommand command) {
        validateOperatorId(command.operatorId());
        String clientId = normalizeClientId(command.clientId());
        String reason = normalizeReason(command.reason());
        if (command.version() < 0) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }

        ApiClient client = repository.findByClientId(clientId).orElse(null);
        if (client == null) {
            auditFailure(command, clientId, Map.of(), OpenApiErrorCode.API_CLIENT_NOT_FOUND);
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_NOT_FOUND);
        }
        Map<String, String> baseDetails = baseDetails(client, reason);
        if (client.version() != command.version()) {
            auditFailure(command, clientId, baseDetails, OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }

        LocalDateTime now = LocalDateTime.now();
        ApiClientStatus previousStatus = client.effectiveStatus(now);
        if (previousStatus != ApiClientStatus.ACTIVE) {
            auditFailure(command, clientId, baseDetails, OpenApiErrorCode.INVALID_API_CLIENT_TRANSITION);
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_TRANSITION);
        }
        client.disable(now);
        try {
            repository.save(client);
        } catch (ConcurrencyFailureException exception) {
            auditFailure(command, clientId, baseDetails, OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
            throw new BusinessException(OpenApiErrorCode.API_CLIENT_STATE_CONFLICT);
        }

        Map<String, String> successDetails = new LinkedHashMap<>(baseDetails);
        successDetails.put("previousStatus", previousStatus.name());
        successDetails.put("currentStatus", client.effectiveStatus(now).name());
        auditWriter.recordSuccess(auditCommand(command, clientId, successDetails));
        log.info("admin_api_client_disabled operator_id={} owner_user_id={} client_id={}",
                command.operatorId(), client.userId(), client.clientId());
        return AdminApiClientItem.from(client, now, ipWhitelistCodec);
    }

    private static Map<String, String> baseDetails(ApiClient client, String reason) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("ownerUserId", client.userId().toString());
        details.put("clientName", client.clientName());
        details.put("reason", reason);
        return details;
    }

    private void auditFailure(
            AdminDisableApiClientCommand command,
            String clientId,
            Map<String, String> details,
            OpenApiErrorCode errorCode) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", errorCode.code());
        auditWriter.recordFailureSafely(auditCommand(command, clientId, controlled));
    }

    private static OperationAuditCommand auditCommand(
            AdminDisableApiClientCommand command,
            String clientId,
            Map<String, String> details) {
        return new OperationAuditCommand(
                command.operatorId(),
                "ADMIN",
                MODULE,
                ADMIN_API_CLIENT_DISABLE,
                TARGET_TYPE,
                clientId,
                details,
                command.clientIp(),
                command.traceId());
    }

    private static void validateOperatorId(Long operatorId) {
        if (operatorId == null || operatorId <= 0) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
    }

    private static String normalizeClientId(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
        String normalized = value.strip();
        if (normalized.length() < 8 || normalized.length() > 64
                || !normalized.matches("[A-Za-z0-9][A-Za-z0-9_-]+")) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
        return normalized;
    }

    private static String normalizeReason(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
        String normalized = value.strip();
        if (normalized.length() > 255) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_REQUEST);
        }
        return normalized;
    }
}
