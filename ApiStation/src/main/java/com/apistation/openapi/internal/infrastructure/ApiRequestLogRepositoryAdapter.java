package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiRequestLog;
import com.apistation.openapi.internal.domain.ApiRequestLogRepository;
import org.springframework.stereotype.Repository;

@Repository
class ApiRequestLogRepositoryAdapter implements ApiRequestLogRepository {

    private final JpaApiRequestLogRepository repository;

    ApiRequestLogRepositoryAdapter(JpaApiRequestLogRepository repository) {
        this.repository = repository;
    }

    @Override
    public ApiRequestLog save(ApiRequestLog requestLog) {
        return repository.saveAndFlush(requestLog);
    }
}
