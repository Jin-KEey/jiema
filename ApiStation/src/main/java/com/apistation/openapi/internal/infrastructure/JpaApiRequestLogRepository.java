package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiRequestLog;
import org.springframework.data.jpa.repository.JpaRepository;

interface JpaApiRequestLogRepository extends JpaRepository<ApiRequestLog, Long> {
}
