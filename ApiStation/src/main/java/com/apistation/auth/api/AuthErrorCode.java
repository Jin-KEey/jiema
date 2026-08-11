package com.apistation.auth.api;

import com.apistation.common.api.error.ErrorCode;

public enum AuthErrorCode implements ErrorCode {

    USERNAME_ALREADY_EXISTS("AUTH_USERNAME_ALREADY_EXISTS", "用户名已存在", 409),
    LOGIN_FAILED("AUTH_LOGIN_FAILED", "用户名或密码错误", 401),
    ACCOUNT_UNAVAILABLE("AUTH_ACCOUNT_UNAVAILABLE", "账号暂不可登录", 403),
    AUTHENTICATION_REQUIRED("AUTH_AUTHENTICATION_REQUIRED", "请先登录", 401),
    CURRENT_PASSWORD_INCORRECT("AUTH_CURRENT_PASSWORD_INCORRECT", "当前密码不正确", 400),
    PASSWORD_POLICY_VIOLATION("AUTH_PASSWORD_POLICY_VIOLATION", "新密码不符合安全要求", 400),
    PASSWORD_REUSE_NOT_ALLOWED("AUTH_PASSWORD_REUSE_NOT_ALLOWED", "新密码不能与当前密码相同", 409),
    USER_NOT_FOUND("AUTH_USER_NOT_FOUND", "用户不存在", 404),
    INVALID_STATUS_TRANSITION("AUTH_INVALID_STATUS_TRANSITION", "不允许进行该用户状态变更", 409),
    CANNOT_CHANGE_OWN_STATUS("AUTH_CANNOT_CHANGE_OWN_STATUS", "管理员不能修改自己的账号状态", 409),
    USER_STATE_CONFLICT("AUTH_USER_STATE_CONFLICT", "用户状态已发生变化，请刷新后重试", 409),
    USER_PROFILE_UNCHANGED("AUTH_USER_PROFILE_UNCHANGED", "用户资料没有发生变化", 409),
    INVALID_USER_QUERY("AUTH_INVALID_USER_QUERY", "用户查询参数不合法", 400),
    USER_NOT_MANAGEABLE("AUTH_USER_NOT_MANAGEABLE", "该账号不属于普通用户管理范围", 409),
    INVALID_AUDIT_QUERY("AUTH_INVALID_AUDIT_QUERY", "审计查询参数不合法", 400);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    AuthErrorCode(String code, String defaultMessage, int httpStatus) {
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
