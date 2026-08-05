package com.apistation.openapi.internal.domain;

import java.util.Optional;

public interface ApiClientRepository {

    Optional<ApiClient> findByClientId(String clientId);

    Optional<ApiClient> findByClientIdAndUserId(String clientId, Long userId);

    ApiClient save(ApiClient client);

    ApiClientSearchResult search(ApiClientSearchCriteria criteria, int page, int size);
}
