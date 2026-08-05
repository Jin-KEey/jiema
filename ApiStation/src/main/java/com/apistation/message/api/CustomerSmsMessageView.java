package com.apistation.message.api;

import java.time.LocalDateTime;

public record CustomerSmsMessageView(
        String content,
        String verificationCode,
        LocalDateTime receivedAt) {

    @Override
    public String toString() {
        return "CustomerSmsMessageView[content=***, verificationCode=***, receivedAt="
                + receivedAt + "]";
    }
}
