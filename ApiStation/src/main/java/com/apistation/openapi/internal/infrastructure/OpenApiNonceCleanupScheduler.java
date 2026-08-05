package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiRequestNonceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class OpenApiNonceCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(OpenApiNonceCleanupScheduler.class);

    private final ApiRequestNonceRepository repository;
    private final OpenApiSignatureProperties properties;

    OpenApiNonceCleanupScheduler(
            ApiRequestNonceRepository repository,
            OpenApiSignatureProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Scheduled(
            initialDelayString = "${apistation.openapi.signature.cleanup-initial-delay:1m}",
            fixedDelayString = "${apistation.openapi.signature.cleanup-fixed-delay:1m}")
    void cleanupExpired() {
        try {
            int removed = repository.cleanupExpired(
                    LocalDateTime.now(), properties.cleanupBatchSize());
            if (removed > 0) {
                log.info("openapi_nonce_cleanup removed={}", removed);
            }
        } catch (DataAccessException exception) {
            log.warn("openapi_nonce_cleanup_failed");
        }
    }
}
