package com.apistation.openapi.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.openapi.api.OpenApiErrorCode;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import com.apistation.openapi.internal.domain.ApiClientRepository;
import com.apistation.openapi.internal.domain.ApiClientSearchCriteria;
import com.apistation.openapi.internal.domain.ApiClientSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
public class AdminApiClientQueryService {

    private final ApiClientRepository repository;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;

    public AdminApiClientQueryService(
            ApiClientRepository repository,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        this.repository = repository;
        this.ipWhitelistCodec = ipWhitelistCodec;
    }

    @Transactional(readOnly = true)
    public AdminApiClientItem get(String clientId) {
        String normalizedClientId = normalizeClientId(clientId);
        LocalDateTime now = LocalDateTime.now();
        ApiClient client = repository.findByClientId(normalizedClientId)
                .orElseThrow(() -> new BusinessException(OpenApiErrorCode.API_CLIENT_NOT_FOUND));
        return AdminApiClientItem.from(client, now, ipWhitelistCodec);
    }

    @Transactional(readOnly = true)
    public AdminApiClientPage search(AdminApiClientQuery query) {
        if (query.userId() != null && query.userId() <= 0) {
            throw invalidQuery();
        }
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw invalidQuery();
        }
        String keyword = normalizeKeyword(query.keyword());
        LocalDateTime now = LocalDateTime.now();
        ApiClientSearchResult result = repository.search(
                new ApiClientSearchCriteria(query.userId(), keyword, query.status(), now),
                query.page(),
                query.size());
        return new AdminApiClientPage(
                result.items().stream()
                        .map(client -> AdminApiClientItem.from(client, now, ipWhitelistCodec))
                        .toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static String normalizeClientId(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw invalidQuery();
        }
        String normalized = clientId.strip();
        if (normalized.length() < 8 || normalized.length() > 64
                || !normalized.matches("[A-Za-z0-9][A-Za-z0-9_-]+")) {
            throw invalidQuery();
        }
        return normalized;
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String normalized = keyword.strip();
        if (normalized.length() > 128) {
            throw invalidQuery();
        }
        return normalized;
    }

    private static BusinessException invalidQuery() {
        return new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
    }
}
