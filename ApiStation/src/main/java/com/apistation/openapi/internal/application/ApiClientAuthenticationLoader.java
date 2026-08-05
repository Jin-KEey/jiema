package com.apistation.openapi.internal.application;

import com.apistation.openapi.api.ApiClientStatus;
import com.apistation.openapi.internal.domain.ApiClient;
import com.apistation.openapi.internal.domain.ApiClientIpWhitelistCodec;
import com.apistation.openapi.internal.domain.ApiClientRepository;
import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class ApiClientAuthenticationLoader {

    private final ApiClientRepository repository;
    private final ApiClientIpWhitelistCodec ipWhitelistCodec;

    ApiClientAuthenticationLoader(
            ApiClientRepository repository,
            ApiClientIpWhitelistCodec ipWhitelistCodec) {
        this.repository = repository;
        this.ipWhitelistCodec = ipWhitelistCodec;
    }

    @Transactional(readOnly = true)
    public Optional<ApiClientAuthenticationMaterial> loadActive(
            String clientId,
            LocalDateTime now) {
        return repository.findByClientId(clientId)
                .filter(client -> client.effectiveStatus(now) == ApiClientStatus.ACTIVE)
                .filter(ApiClientAuthenticationLoader::hasProtectedSecret)
                .flatMap(this::material);
    }

    private static boolean hasProtectedSecret(ApiClient client) {
        return client.secretCiphertext() != null && !client.secretCiphertext().isBlank()
                && client.secretKeyVersion() != null && !client.secretKeyVersion().isBlank();
    }

    private Optional<ApiClientAuthenticationMaterial> material(ApiClient client) {
        try {
            return Optional.of(new ApiClientAuthenticationMaterial(
                    client.id(),
                    client.userId(),
                    client.clientId(),
                    client.version(),
                    client.rateLimitPerMinute(),
                    ipWhitelistCodec.decode(client.ipWhitelistJson()),
                    new ProtectedApiClientSecret(
                            client.secretCiphertext(),
                            client.secretKeyVersion())));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }
}
