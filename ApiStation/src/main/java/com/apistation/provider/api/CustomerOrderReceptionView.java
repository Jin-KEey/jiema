package com.apistation.provider.api;

import java.time.LocalDateTime;

public record CustomerOrderReceptionView(
        String orderNo,
        String phoneNumber,
        String phoneNumberMasked,
        String numberStatus,
        LocalDateTime allocatedAt,
        LocalDateTime expiresAt,
        CustomerSmsMessagePage messages) {
}
