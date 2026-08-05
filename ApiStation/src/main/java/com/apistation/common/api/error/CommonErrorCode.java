package com.apistation.common.api.error;

public enum CommonErrorCode implements ErrorCode {

    SUCCESS("COMMON_SUCCESS", "成功", 200),
    INVALID_REQUEST("COMMON_INVALID_REQUEST", "请求格式或参数不正确", 400),
    VALIDATION_FAILED("COMMON_VALIDATION_FAILED", "请求参数校验失败", 400),
    UNAUTHORIZED("COMMON_UNAUTHORIZED", "请先完成身份认证", 401),
    FORBIDDEN("COMMON_FORBIDDEN", "没有权限执行该操作", 403),
    RESOURCE_NOT_FOUND("COMMON_RESOURCE_NOT_FOUND", "请求的资源不存在", 404),
    METHOD_NOT_ALLOWED("COMMON_METHOD_NOT_ALLOWED", "请求方法不受支持", 405),
    CONFLICT("COMMON_CONFLICT", "当前请求与资源状态冲突", 409),
    UNSUPPORTED_MEDIA_TYPE("COMMON_UNSUPPORTED_MEDIA_TYPE", "请求内容类型不受支持", 415),
    INTERNAL_ERROR("COMMON_INTERNAL_ERROR", "系统内部错误", 500);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    CommonErrorCode(String code, String defaultMessage, int httpStatus) {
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
