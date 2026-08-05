package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.SensitiveTextCipher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
class MessageProtectionConfiguration {

    private static final String[] RESERVED_SECRET_VARIABLES = {
            "DB_PASSWORD",
            "REDIS_PASSWORD",
            "APISTATION_API_CLIENT_SECRET_PROTECTION_ACTIVE_ENCRYPTION_KEY",
            "APISTATION_API_CLIENT_SECRET_PROTECTION_PREVIOUS_ENCRYPTION_KEY"
    };
    private static final String PROVIDER_SECRET_PREFIX = "APISTATION_PROVIDER_SECRET_";

    @Bean
    @ConditionalOnProperty(
            prefix = "apistation.message.protection",
            name = "enabled",
            havingValue = "true")
    SensitiveTextCipher sensitiveTextCipher(MessageProtectionProperties properties) {
        validateIndependentKeys(properties, System.getenv());
        return new AesGcmSensitiveTextCipher(properties);
    }

    static void validateIndependentKeys(
            MessageProtectionProperties properties,
            Map<String, String> environment) {
        if (!properties.enabled()) {
            return;
        }
        validateIndependentKey(properties.encryptionKey(), environment);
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
        return new IllegalArgumentException("message protection key reuses a reserved secret");
    }
}
