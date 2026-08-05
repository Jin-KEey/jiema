package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
class ApiClientSecretProtectionConfiguration {

    private static final String[] RESERVED_SECRET_VARIABLES = {
            "DB_PASSWORD",
            "REDIS_PASSWORD",
            "APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY"
    };
    private static final String PROVIDER_SECRET_PREFIX = "APISTATION_PROVIDER_SECRET_";

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.openapi.client-secret-protection",
            name = "enabled",
            havingValue = "true")
    ApiClientSecretCipher apiClientSecretCipher(ApiClientSecretProtectionProperties properties) {
        validateIndependentKeys(properties, System.getenv());
        return new AesGcmApiClientSecretCipher(properties);
    }

    static void validateIndependentKeys(
            ApiClientSecretProtectionProperties properties,
            Map<String, String> environment) {
        if (!properties.enabled()) {
            return;
        }
        validateIndependentKey(properties.activeEncryptionKey(), environment);
        if (properties.previousEncryptionKey() != null) {
            validateIndependentKey(properties.previousEncryptionKey(), environment);
        }
    }

    private static void validateIndependentKey(String key, Map<String, String> environment) {
        for (String variable : RESERVED_SECRET_VARIABLES) {
            if (sameNonEmptyValue(key, environment.get(variable))) {
                throw reservedReuse();
            }
        }
        environment.forEach((name, value) -> {
            if (name.startsWith(PROVIDER_SECRET_PREFIX) && sameNonEmptyValue(key, value)) {
                throw reservedReuse();
            }
        });
    }

    private static boolean sameNonEmptyValue(String key, String candidate) {
        return candidate != null && !candidate.isEmpty() && key.equals(candidate);
    }

    private static IllegalArgumentException reservedReuse() {
        return new IllegalArgumentException("API client secret protection key reuses a reserved secret");
    }
}

