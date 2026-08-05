package com.apistation.auth.internal.application;

import com.apistation.auth.api.AuthErrorCode;
import com.apistation.auth.internal.domain.OperationAudit;
import com.apistation.auth.internal.domain.OperationAuditRepository;
import com.apistation.auth.internal.domain.OperationAuditSearchCriteria;
import com.apistation.auth.internal.domain.OperationAuditSearchResult;
import com.apistation.common.api.error.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Service
public class OperationAuditQueryService {

    private static final Set<String> ALLOWED_RESULTS = Set.of("SUCCESS", "FAILED");
    private static final Set<String> ALLOWED_DETAIL_FIELDS = Set.of(
            "previousStatus",
            "currentStatus",
            "requestedStatus",
            "reason",
            "errorCode",
            "countryCode",
            "nameCn",
            "serviceCode",
            "serviceName",
            "skuCode",
            "countryId",
            "serviceId",
            "operatorCode",
            "salePrice",
            "currency",
            "userId",
            "changedFields");

    private final OperationAuditRepository operationAuditRepository;
    private final ObjectMapper objectMapper;

    public OperationAuditQueryService(
            OperationAuditRepository operationAuditRepository,
            ObjectMapper objectMapper) {
        this.operationAuditRepository = operationAuditRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public OperationAuditPage search(OperationAuditQuery query) {
        validate(query);
        OperationAuditSearchResult result = operationAuditRepository.search(
                new OperationAuditSearchCriteria(
                        query.operatorId(),
                        normalizeCode(query.operation()),
                        normalizeResult(query.result()),
                        normalizeCode(query.targetType()),
                        normalizeText(query.targetId()),
                        query.from(),
                        query.to()),
                query.page(),
                query.size());
        return new OperationAuditPage(
                result.items().stream().map(this::toItem).toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private void validate(OperationAuditQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(AuthErrorCode.INVALID_AUDIT_QUERY);
        }
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
            throw new BusinessException(AuthErrorCode.INVALID_AUDIT_QUERY);
        }
        String result = normalizeResult(query.result());
        if (result != null && !ALLOWED_RESULTS.contains(result)) {
            throw new BusinessException(AuthErrorCode.INVALID_AUDIT_QUERY);
        }
    }

    private OperationAuditItem toItem(OperationAudit audit) {
        return new OperationAuditItem(
                audit.id(),
                audit.operatorId(),
                audit.operatorType(),
                audit.module(),
                audit.operation(),
                audit.targetType(),
                audit.targetId(),
                audit.result(),
                decodeDetails(audit.detailJson()),
                audit.clientIp(),
                audit.traceId(),
                audit.createdAt());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> decodeDetails(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> storedDetails = objectMapper.readValue(detailJson, Map.class);
            Map<String, Object> controlledDetails = new LinkedHashMap<>();
            storedDetails.forEach((key, value) -> {
                if (ALLOWED_DETAIL_FIELDS.contains(key) && value instanceof String) {
                    controlledDetails.put(key, value);
                }
            });
            return controlledDetails;
        } catch (Exception exception) {
            throw new IllegalStateException("Stored operation audit details are not valid JSON", exception);
        }
    }

    private static String normalizeResult(String value) {
        return normalizeCode(value);
    }

    private static String normalizeCode(String value) {
        String normalized = normalizeText(value);
        return normalized == null ? null : normalized.toUpperCase(Locale.ROOT);
    }

    private static String normalizeText(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }
}
