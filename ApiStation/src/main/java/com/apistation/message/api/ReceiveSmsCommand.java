package com.apistation.message.api;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

public record ReceiveSmsCommand(
        String providerCode,
        String externalAllocationId,
        String externalMessageId,
        String content,
        Instant receivedAt) {

    public ReceiveSmsCommand {
        providerCode = code(providerCode, "providerCode", 64).toUpperCase(Locale.ROOT);
        externalAllocationId = identifier(externalAllocationId, "externalAllocationId", 128);
        externalMessageId = identifier(externalMessageId, "externalMessageId", 128);
        content = sensitiveText(content, 4096);
        receivedAt = Objects.requireNonNull(receivedAt, "receivedAt must not be null");
    }

    @Override
    public String toString() {
        return "ReceiveSmsCommand[providerCode=" + providerCode
                + ", externalAllocationId=" + externalAllocationId
                + ", externalMessageId=" + externalMessageId
                + ", content=***, receivedAt=" + receivedAt + "]";
    }

    private static String code(String value, String field, int maxLength) {
        String normalized = identifier(value, field, maxLength).toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9][A-Z0-9_-]*")) {
            throw new IllegalArgumentException(field + " format is invalid");
        }
        return normalized;
    }

    private static String identifier(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.strip();
        if (normalized.isEmpty() || normalized.length() > maxLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static String sensitiveText(String value, int maxLength) {
        Objects.requireNonNull(value, "content must not be null");
        if (value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException("content is invalid");
        }
        return value;
    }
}
