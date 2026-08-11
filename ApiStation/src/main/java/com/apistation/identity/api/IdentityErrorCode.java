package com.apistation.identity.api;

import com.apistation.common.api.error.ErrorCode;

public enum IdentityErrorCode implements ErrorCode {

    INVALID_QUERY("IDENTITY_INVALID_QUERY", "身份信息查询参数不合法", 400),
    INVALID_IMPORT("IDENTITY_INVALID_IMPORT", "身份信息导入文件不合法", 400),
    IMPORT_TOO_LARGE("IDENTITY_IMPORT_TOO_LARGE", "身份信息导入文件过大", 413),
    PRICE_INVALID("IDENTITY_PRICE_INVALID", "身份信息单价不合法", 400),
    PRICE_STATE_CONFLICT("IDENTITY_PRICE_STATE_CONFLICT", "身份信息价格已变化，请刷新后重试", 409),
    INVENTORY_NOT_FOUND("IDENTITY_INVENTORY_NOT_FOUND", "身份信息不存在", 404),
    INVENTORY_DUPLICATE("IDENTITY_INVENTORY_DUPLICATE", "该身份信息已存在", 409),
    INVENTORY_DELETE_CONFLICT("IDENTITY_INVENTORY_DELETE_CONFLICT", "已使用的身份信息不能删除", 409),
    INVENTORY_EMPTY("IDENTITY_INVENTORY_EMPTY", "暂无可购买的身份信息", 409),
    PURCHASE_INVALID("IDENTITY_PURCHASE_INVALID", "购买身份信息请求不合法", 400),
    PURCHASE_NOT_FOUND("IDENTITY_PURCHASE_NOT_FOUND", "身份信息购买记录不存在", 404),
    PURCHASE_EXPIRED("IDENTITY_PURCHASE_EXPIRED", "身份信息已超过查看有效期", 404),
    PURCHASE_IDEMPOTENCY_CONFLICT("IDENTITY_PURCHASE_IDEMPOTENCY_CONFLICT", "幂等键已用于其他购买请求", 409),
    WALLET_UNAVAILABLE("IDENTITY_WALLET_UNAVAILABLE", "钱包不可用，请先开通 CNY 钱包", 409),
    INSUFFICIENT_BALANCE("IDENTITY_INSUFFICIENT_BALANCE", "钱包余额不足", 409),
    PURCHASE_STATE_CONFLICT("IDENTITY_PURCHASE_STATE_CONFLICT", "身份信息购买状态发生变化，请重试", 409);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    IdentityErrorCode(String code, String defaultMessage, int httpStatus) {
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
