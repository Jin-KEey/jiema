package com.apistation.message.api;

public record CustomerSmsMessageQuery(
        Long userId,
        String orderNo,
        int page,
        int size) {
}
