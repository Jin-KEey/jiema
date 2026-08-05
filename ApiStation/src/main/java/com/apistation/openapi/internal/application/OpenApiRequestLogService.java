package com.apistation.openapi.internal.application;

import com.apistation.openapi.internal.domain.ApiRequestLog;
import com.apistation.openapi.internal.domain.ApiRequestLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;

@Service
public class OpenApiRequestLogService {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final ApiRequestLogRepository repository;

    public OpenApiRequestLogService(ApiRequestLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(OpenApiRequestLogCommand command) {
        repository.save(ApiRequestLog.create(
                UUID.randomUUID().toString(),
                command.requestId(),
                command.apiClientId(),
                command.userId(),
                command.httpMethod(),
                command.requestPath(),
                command.clientIp(),
                command.httpStatus(),
                command.businessCode(),
                command.success(),
                command.durationMillis(),
                command.requestHash(),
                LocalDateTime.now(BUSINESS_ZONE)));
    }
}
