package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiClientCredentialIssuer;
import com.apistation.openapi.internal.domain.ApiClientCredentialMaterial;
import com.apistation.openapi.internal.domain.ApiClientSecretCipher;
import com.apistation.openapi.internal.domain.IssuedApiClientCredential;
import com.apistation.openapi.internal.domain.ProtectedApiClientSecret;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

@Component
@ConditionalOnProperty(
        prefix = "apistation.openapi.client-secret-protection",
        name = "enabled",
        havingValue = "true")
final class SecureApiClientCredentialIssuer implements ApiClientCredentialIssuer {

    private static final int CLIENT_ID_RANDOM_BYTES = 24;
    private static final int CLIENT_SECRET_RANDOM_BYTES = 32;
    private static final String CLIENT_ID_PREFIX = "client_";
    private static final String CLIENT_SECRET_PREFIX = "secret_";

    private final PasswordEncoder passwordEncoder;
    private final ApiClientSecretCipher secretCipher;
    private final SecureRandom secureRandom;

    @Autowired
    SecureApiClientCredentialIssuer(
            PasswordEncoder passwordEncoder,
            ApiClientSecretCipher secretCipher) {
        this(passwordEncoder, secretCipher, new SecureRandom());
    }

    SecureApiClientCredentialIssuer(
            PasswordEncoder passwordEncoder,
            ApiClientSecretCipher secretCipher,
            SecureRandom secureRandom) {
        this.passwordEncoder = passwordEncoder;
        this.secretCipher = secretCipher;
        this.secureRandom = secureRandom;
    }

    @Override
    public IssuedApiClientCredential issueForNewClient(Long userId) {
        requireUserId(userId);
        return issue(userId, CLIENT_ID_PREFIX + randomToken(CLIENT_ID_RANDOM_BYTES));
    }

    @Override
    public IssuedApiClientCredential issueForExistingClient(Long userId, String clientId) {
        requireUserId(userId);
        if (clientId == null || clientId.isBlank()) {
            throw new IllegalArgumentException("clientId must not be blank");
        }
        return issue(userId, clientId.strip());
    }

    private IssuedApiClientCredential issue(Long userId, String clientId) {
        String clientSecret = CLIENT_SECRET_PREFIX + randomToken(CLIENT_SECRET_RANDOM_BYTES);
        char[] secretChars = clientSecret.toCharArray();
        try {
            String secretHash = passwordEncoder.encode(clientSecret);
            ProtectedApiClientSecret protectedSecret = secretCipher.encrypt(
                    clientId, userId, secretChars);
            ApiClientCredentialMaterial material = new ApiClientCredentialMaterial(
                    secretHash,
                    protectedSecret.ciphertext(),
                    protectedSecret.keyVersion());
            return new IssuedApiClientCredential(clientId, clientSecret, material);
        } finally {
            Arrays.fill(secretChars, '\0');
        }
    }

    private String randomToken(int byteLength) {
        byte[] bytes = new byte[byteLength];
        try {
            secureRandom.nextBytes(bytes);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static void requireUserId(Long userId) {
        if (userId == null || userId <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
    }

    @Override
    public String toString() {
        return "SecureApiClientCredentialIssuer[secret=***]";
    }
}
