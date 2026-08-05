package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

interface JpaApiClientRepository
        extends JpaRepository<ApiClient, Long>, JpaSpecificationExecutor<ApiClient> {

    Optional<ApiClient> findByClientId(String clientId);

    Optional<ApiClient> findByClientIdAndUserId(String clientId, Long userId);
}
