package com.apistation.message.internal.domain;

import java.time.LocalDateTime;

public record EncryptedSmsMessageItem(
        String contentCiphertext,
        String contentKeyVersion,
        String verificationCodeCiphertext,
        String verificationCodeKeyVersion,
        LocalDateTime receivedAt) {

    @Override
    public String toString() {
        return "EncryptedSmsMessageItem[contentCiphertext=***, contentKeyVersion="
                + contentKeyVersion + ", verificationCodeCiphertext=***"
                + ", verificationCodeKeyVersion=" + verificationCodeKeyVersion
                + ", receivedAt=" + receivedAt + "]";
    }
}
