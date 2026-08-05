package com.apistation.common.api.response;

import java.util.Objects;

public record ApiErrorDetail(String field, String message) {

    public ApiErrorDetail {
        field = requireText(field, "field");
        message = requireText(message, "message");
    }

    private static String requireText(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
