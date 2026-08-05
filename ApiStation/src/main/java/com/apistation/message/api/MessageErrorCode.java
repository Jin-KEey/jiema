package com.apistation.message.api;

import com.apistation.common.api.error.ErrorCode;

public enum MessageErrorCode implements ErrorCode {

    INVALID_MESSAGE("MESSAGE_INVALID", "短信消息参数不合法", 400),
    INVALID_QUERY("MESSAGE_INVALID_QUERY", "短信查询参数不合法", 400),
    PROTECTION_UNAVAILABLE(
            "MESSAGE_PROTECTION_UNAVAILABLE", "短信保护数据暂时不可读取", 503),
    NUMBER_NOT_FOUND("MESSAGE_NUMBER_NOT_FOUND", "短信号码不存在", 404),
    NUMBER_NOT_ACTIVE("MESSAGE_NUMBER_NOT_ACTIVE", "短信号码当前不可接收消息", 409),
    ORDER_NOT_FOUND("MESSAGE_ORDER_NOT_FOUND", "短信所属订单不存在", 404),
    ORDER_NOT_READY("MESSAGE_ORDER_NOT_READY", "订单当前状态不可接收短信", 409),
    MESSAGE_CONFLICT("MESSAGE_CONFLICT", "短信消息与既有记录冲突", 409),
    FUNDS_CONFLICT("MESSAGE_FUNDS_CONFLICT", "订单完成资金状态冲突", 409);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    MessageErrorCode(String code, String defaultMessage, int httpStatus) {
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
