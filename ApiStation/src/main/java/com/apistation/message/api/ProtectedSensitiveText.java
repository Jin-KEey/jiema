package com.apistation.message.api;

import java.util.Objects;

/** 已完成应用层保护的敏感文本，只允许在受控持久化边界内使用。 */
public record ProtectedSensitiveText(String ciphertext, String keyedHash, String keyVersion) {

    public ProtectedSensitiveText {
        ciphertext = Objects.requireNonNull(ciphertext, "ciphertext must not be null");
        keyedHash = Objects.requireNonNull(keyedHash, "keyedHash must not be null");
        keyVersion = Objects.requireNonNull(keyVersion, "keyVersion must not be null");
        if (!(ciphertext.startsWith("v1:") || ciphertext.startsWith("v2:"))
                || !keyedHash.matches("[0-9a-f]{64}")
                || !keyVersion.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
            throw new IllegalArgumentException("protected sensitive text is invalid");
        }
    }

    @Override
    public String toString() {
        return "ProtectedSensitiveText[ciphertext=***, keyedHash=***, keyVersion="
                + keyVersion + "]";
    }
}
