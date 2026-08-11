package com.apistation.provider.api;

import java.time.LocalDateTime;

public record CustomerSmsNumberView(
        String phoneNumber,
        String phoneNumberMasked,
        String numberStatus,
        LocalDateTime allocatedAt,
        LocalDateTime expiresAt) {
}
