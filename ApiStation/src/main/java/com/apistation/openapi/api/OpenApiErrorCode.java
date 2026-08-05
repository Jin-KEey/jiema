package com.apistation.openapi.api;

import com.apistation.common.api.error.ErrorCode;

public enum OpenApiErrorCode implements ErrorCode {

    API_CLIENT_NOT_FOUND("OPENAPI_API_CLIENT_NOT_FOUND", "API 客户端不存在", 404),
    API_CLIENT_STATE_CONFLICT("OPENAPI_API_CLIENT_STATE_CONFLICT", "API 客户端数据已发生变化，请刷新后重试", 409),
    INVALID_API_CLIENT_TRANSITION("OPENAPI_INVALID_API_CLIENT_TRANSITION", "不允许进行该 API 客户端状态变更", 409),
    INVALID_API_CLIENT_REQUEST("OPENAPI_INVALID_API_CLIENT_REQUEST", "API 客户端请求参数不合法", 400),
    INVALID_API_CLIENT_QUERY("OPENAPI_INVALID_API_CLIENT_QUERY", "API 客户端查询参数不合法", 400),
    API_AUTHENTICATION_FAILED("OPENAPI_AUTHENTICATION_FAILED", "开放 API 身份认证失败", 401),
    API_AUTHENTICATION_UNAVAILABLE("OPENAPI_AUTHENTICATION_UNAVAILABLE", "开放 API 身份认证暂时不可用", 503),
    API_RATE_LIMIT_EXCEEDED("OPENAPI_RATE_LIMIT_EXCEEDED", "开放 API 请求频率超出限制", 429),
    API_RATE_LIMIT_UNAVAILABLE("OPENAPI_RATE_LIMIT_UNAVAILABLE", "开放 API 限流服务暂时不可用", 503),
    API_REQUEST_TOO_LARGE("OPENAPI_REQUEST_TOO_LARGE", "开放 API 请求体过大", 413);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    OpenApiErrorCode(String code, String defaultMessage, int httpStatus) {
        this.code = code;
        this.defaultMessage = defaultMessage;
        this.httpStatus = httpStatus;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public String defaultMessage() {
        return defaultMessage;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}
