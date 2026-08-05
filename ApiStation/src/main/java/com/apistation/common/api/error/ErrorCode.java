package com.apistation.common.api.error;

/**
 * Stable error contract shared by all ApiStation modules.
 */
public interface ErrorCode {

    String code();

    String defaultMessage();

    int httpStatus();
}
