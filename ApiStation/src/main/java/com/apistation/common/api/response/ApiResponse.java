package com.apistation.common.api.response;

import com.apistation.common.api.error.CommonErrorCode;
import com.apistation.common.api.error.ErrorCode;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record ApiResponse<T>(
        boolean success,
        String code,
        String message,
        T data,
        List<ApiErrorDetail> errors,
        Instant timestamp) {

    public ApiResponse {
        code = requireText(code, "code");
        message = requireText(message, "message");
        errors = errors == null ? List.of() : List.copyOf(errors);
        timestamp = Objects.requireNonNullElseGet(timestamp, Instant::now);
    }

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(
                true,
                CommonErrorCode.SUCCESS.code(),
                CommonErrorCode.SUCCESS.defaultMessage(),
                data,
                List.of(),
                Instant.now());
    }

    public static ApiResponse<Void> failure(ErrorCode errorCode) {
        return failure(errorCode, errorCode.defaultMessage(), List.of());
    }

    public static ApiResponse<Void> failure(ErrorCode errorCode, String message) {
        return failure(errorCode, message, List.of());
    }

    public static ApiResponse<Void> failure(
            ErrorCode errorCode,
            String message,
            List<ApiErrorDetail> errors) {
        Objects.requireNonNull(errorCode, "errorCode must not be null");
        String resolvedMessage = message == null || message.isBlank()
                ? errorCode.defaultMessage()
                : message;
        return new ApiResponse<>(
                false,
                errorCode.code(),
                resolvedMessage,
                null,
                errors,
                Instant.now());
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
