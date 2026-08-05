package com.apistation.openapi.internal.domain;

public interface ApiClientSecretCipher {

    ProtectedApiClientSecret encrypt(String clientId, Long userId, char[] plaintext);

    char[] decrypt(String clientId, Long userId, ProtectedApiClientSecret protectedSecret);
}

