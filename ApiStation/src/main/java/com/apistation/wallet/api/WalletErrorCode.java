package com.apistation.wallet.api;

import com.apistation.common.api.error.ErrorCode;

public enum WalletErrorCode implements ErrorCode {

    ACCOUNT_NOT_FOUND("WALLET_ACCOUNT_NOT_FOUND", "钱包账户不存在", 404),
    ACCOUNT_STATE_CONFLICT("WALLET_ACCOUNT_STATE_CONFLICT", "钱包账户数据已发生变化，请刷新后重试", 409),
    ACCOUNT_UNAVAILABLE("WALLET_ACCOUNT_UNAVAILABLE", "钱包账户当前不可进行资金操作", 409),
    INSUFFICIENT_AVAILABLE_BALANCE("WALLET_INSUFFICIENT_AVAILABLE_BALANCE", "钱包可用余额不足", 409),
    INSUFFICIENT_FROZEN_BALANCE("WALLET_INSUFFICIENT_FROZEN_BALANCE", "钱包冻结余额不足", 409),
    BALANCE_LIMIT_EXCEEDED("WALLET_BALANCE_LIMIT_EXCEEDED", "钱包余额超过可支持范围", 409),
    INVALID_ACCOUNT_STATUS_TRANSITION(
            "WALLET_INVALID_ACCOUNT_STATUS_TRANSITION", "不允许进行该钱包账户状态变更", 409),
    INVALID_ACCOUNT_QUERY("WALLET_INVALID_ACCOUNT_QUERY", "钱包账户查询参数不合法", 400),
    TRANSACTION_NOT_FOUND("WALLET_TRANSACTION_NOT_FOUND", "资金流水不存在", 404),
    INVALID_TRANSACTION_REQUEST("WALLET_INVALID_TRANSACTION_REQUEST", "资金流水请求参数不合法", 400),
    INVALID_TRANSACTION_QUERY("WALLET_INVALID_TRANSACTION_QUERY", "资金流水查询参数不合法", 400),
    INVALID_TRANSACTION_REFERENCE("WALLET_INVALID_TRANSACTION_REFERENCE", "资金流水引用关系不合法", 409),
    TRANSACTION_REFERENCE_EXCEEDED("WALLET_TRANSACTION_REFERENCE_EXCEEDED", "关联资金流水的可处理金额不足", 409),
    IDEMPOTENCY_CONFLICT("WALLET_IDEMPOTENCY_CONFLICT", "幂等键已用于不同的资金请求", 409),
    TRANSACTION_STATE_CONFLICT("WALLET_TRANSACTION_STATE_CONFLICT", "资金数据已发生变化，请重试", 409),
    RECHARGE_NOT_FOUND("WALLET_RECHARGE_NOT_FOUND", "充值单不存在", 404),
    INVALID_RECHARGE_REQUEST("WALLET_INVALID_RECHARGE_REQUEST", "充值请求参数不合法", 400),
    INVALID_RECHARGE_QUERY("WALLET_INVALID_RECHARGE_QUERY", "充值单查询参数不合法", 400),
    RECHARGE_IDEMPOTENCY_CONFLICT(
            "WALLET_RECHARGE_IDEMPOTENCY_CONFLICT", "幂等键已用于不同的充值请求", 409),
    RECHARGE_STATE_CONFLICT("WALLET_RECHARGE_STATE_CONFLICT", "充值单数据已发生变化，请重试", 409);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    WalletErrorCode(String code, String defaultMessage, int httpStatus) {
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
