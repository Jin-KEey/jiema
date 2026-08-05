package com.apistation.order.api;

import com.apistation.common.api.error.ErrorCode;

public enum OrderErrorCode implements ErrorCode {

    INVALID_CANCEL_REQUEST("ORDER_INVALID_CANCEL_REQUEST", "订单取消请求参数不合法", 400),
    ORDER_NOT_CANCELLABLE("ORDER_NOT_CANCELLABLE", "订单当前状态不可取消", 409),
    ORDER_NOT_READY_FOR_MESSAGE("ORDER_NOT_READY_FOR_MESSAGE", "订单当前状态不可接收短信", 409),

    INVALID_QUERY("ORDER_INVALID_QUERY", "订单查询参数不合法", 400),
    INVALID_CREATE_REQUEST("ORDER_INVALID_CREATE_REQUEST", "订单创建请求参数不合法", 400),
    PRODUCT_UNAVAILABLE("ORDER_PRODUCT_UNAVAILABLE", "所选商品当前不可购买", 409),
    WALLET_UNAVAILABLE("ORDER_WALLET_UNAVAILABLE", "当前币种的钱包账户不可用", 409),
    INSUFFICIENT_BALANCE("ORDER_INSUFFICIENT_BALANCE", "钱包可用余额不足", 409),
    DAILY_LIMIT_EXCEEDED("ORDER_DAILY_LIMIT_EXCEEDED", "已达到该商品的单日购买上限", 409),
    IDEMPOTENCY_CONFLICT("ORDER_IDEMPOTENCY_CONFLICT", "幂等键已用于不同的订单请求", 409),
    INVALID_FUNDS_REQUEST("ORDER_INVALID_FUNDS_REQUEST", "订单资金操作请求不合法", 400),
    ORDER_NOT_FOUND("ORDER_NOT_FOUND", "订单不存在", 404),
    FUNDS_NOT_RESERVED("ORDER_FUNDS_NOT_RESERVED", "订单没有可用的冻结资金", 409),
    FUNDS_NOT_DEBITED("ORDER_FUNDS_NOT_DEBITED", "订单没有可退款的扣款流水", 409),
    FUNDS_STATE_CONFLICT("ORDER_FUNDS_STATE_CONFLICT", "订单资金状态冲突，请刷新后重试", 409),
    STATE_CONFLICT("ORDER_STATE_CONFLICT", "订单数据已发生变化，请重试", 409);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    OrderErrorCode(String code, String defaultMessage, int httpStatus) {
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
