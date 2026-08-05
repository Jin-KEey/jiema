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
public class ApiClientQueryService {

    private final ApiClientRepository repository;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;

    public ApiClientQueryService(
            ApiClientRepository repository,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        this.repository = repository;
        this.ipWhitelistCodec = ipWhitelistCodec;
    }

    @Transactional(readOnly = true)
    public ApiClientItem get(Long userId, String clientId) {
        validateUserId(userId);
        String normalizedClientId = normalizeClientId(clientId);
        LocalDateTime now = LocalDateTime.now();
        ApiClient client = repository.findByClientIdAndUserId(normalizedClientId, userId)
                .orElseThrow(() -> new BusinessException(OpenApiErrorCode.API_CLIENT_NOT_FOUND));
        return ApiClientItem.from(client, now, ipWhitelistCodec);
    }

    @Transactional(readOnly = true)
    public ApiClientPage search(ApiClientQuery query) {
        validateUserId(query.userId());
        if (query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
        }
        String keyword = normalizeKeyword(query.keyword());
        LocalDateTime now = LocalDateTime.now();
        ApiClientSearchResult result = repository.search(
                new ApiClientSearchCriteria(query.userId(), keyword, query.status(), now),
                query.page(),
                query.size());
        return new ApiClientPage(
                result.items().stream()
                        .map(client -> ApiClientItem.from(client, now, ipWhitelistCodec))
                        .toList(),
                query.page(),
                query.size(),
                result.totalElements(),
                result.totalPages());
    }

    private static void validateUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
        }
    }

    private static String normalizeClientId(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
        }
        return clientId.strip();
    }

    private static String normalizeKeyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String normalized = keyword.strip();
        if (normalized.length() > 128) {
            throw new BusinessException(OpenApiErrorCode.INVALID_API_CLIENT_QUERY);
        }
        return normalized;
    }
}
