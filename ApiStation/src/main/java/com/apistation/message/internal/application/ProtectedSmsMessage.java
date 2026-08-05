package com.apistation.message.internal.application;

import java.time.LocalDateTime;
import java.util.Objects;

record ProtectedSmsMessage(
        String providerCode,
        String externalAllocationId,
        String externalMessageId,
        String dedupKey,
        String contentCiphertext,
        String contentKeyVersion,
        String contentHash,
        String verificationCodeCiphertext,
        String verificationCodeKeyVersion,
        LocalDateTime receivedAt,
        LocalDateTime processedAt) {

    ProtectedSmsMessage {
        providerCode = Objects.requireNonNull(providerCode, "providerCode must not be null");
        externalAllocationId = Objects.requireNonNull(
                externalAllocationId, "externalAllocationId must not be null");
        externalMessageId = Objects.requireNonNull(
                externalMessageId, "externalMessageId must not be null");
        dedupKey = Objects.requireNonNull(dedupKey, "dedupKey must not be null");
        contentCiphertext = Objects.requireNonNull(
                contentCiphertext, "contentCiphertext must not be null");
        contentKeyVersion = Objects.requireNonNull(
                contentKeyVersion, "contentKeyVersion must not be null");
        contentHash = Objects.requireNonNull(contentHash, "contentHash must not be null");
        if ((verificationCodeCiphertext == null) != (verificationCodeKeyVersion == null)) {
            throw new IllegalArgumentException("verification code protection is incomplete");
        }
        receivedAt = Objects.requireNonNull(receivedAt, "receivedAt must not be null");
        processedAt = Objects.requireNonNull(processedAt, "processedAt must not be null");
    }

    @Override
    public String toString() {
        return "ProtectedSmsMessage[providerCode=" + providerCode
                + ", externalAllocationId=" + externalAllocationId
                + ", externalMessageId=" + externalMessageId
                + ", dedupKey=" + dedupKey
                + ", contentCiphertext=***, contentKeyVersion=" + contentKeyVersion
                + ", contentHash=" + contentHash
                + ", verificationCodeCiphertext=***, verificationCodeKeyVersion="
                + verificationCodeKeyVersion
                + ", receivedAt=" + receivedAt
                + ", processedAt=" + processedAt + "]";
    }
}
