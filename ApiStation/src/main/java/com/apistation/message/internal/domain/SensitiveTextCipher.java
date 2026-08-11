package com.apistation.message.internal.domain;

import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.SensitiveTextProtector;

public interface SensitiveTextCipher extends SensitiveTextProtector, com.apistation.message.api.SensitiveTextReader {

    String encrypt(String plaintext);

    String decrypt(String ciphertext, String keyVersion);

    String keyedHash(String plaintext);

    String activeKeyVersion();

    @Override
    default ProtectedSensitiveText protect(String plaintext) {
        return new ProtectedSensitiveText(
                encrypt(plaintext), keyedHash(plaintext), activeKeyVersion());
    }
}
