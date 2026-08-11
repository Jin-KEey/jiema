package com.apistation.provider.api;

import java.time.LocalDateTime;

public record CustomerSmsMessageView(
        String content,
        String verificationCode,
        LocalDateTime receivedAt) {
}
