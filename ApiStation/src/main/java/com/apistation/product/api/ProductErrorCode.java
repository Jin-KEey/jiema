package com.apistation.product.api;

import com.apistation.common.api.error.ErrorCode;

public enum ProductErrorCode implements ErrorCode {

    COUNTRY_CODE_ALREADY_EXISTS("PRODUCT_COUNTRY_CODE_ALREADY_EXISTS", "国家或地区编码已存在", 409),
    COUNTRY_NOT_FOUND("PRODUCT_COUNTRY_NOT_FOUND", "国家或地区不存在", 404),
    COUNTRY_STATE_CONFLICT("PRODUCT_COUNTRY_STATE_CONFLICT", "国家或地区数据已发生变化，请刷新后重试", 409),
    INVALID_COUNTRY_STATUS_TRANSITION("PRODUCT_INVALID_COUNTRY_STATUS_TRANSITION", "不允许进行该国家或地区状态变更", 409),
    COUNTRY_IN_USE("PRODUCT_COUNTRY_IN_USE", "国家或地区已被商品引用，不能删除", 409),
    INVALID_COUNTRY_QUERY("PRODUCT_INVALID_COUNTRY_QUERY", "国家或地区查询参数不合法", 400),
    SERVICE_CODE_ALREADY_EXISTS("PRODUCT_SERVICE_CODE_ALREADY_EXISTS", "服务项目编码已存在", 409),
    SERVICE_NOT_FOUND("PRODUCT_SERVICE_NOT_FOUND", "服务项目不存在", 404),
    SERVICE_STATE_CONFLICT("PRODUCT_SERVICE_STATE_CONFLICT", "服务项目数据已发生变化，请刷新后重试", 409),
    INVALID_SERVICE_STATUS_TRANSITION("PRODUCT_INVALID_SERVICE_STATUS_TRANSITION", "不允许进行该服务项目状态变更", 409),
    SERVICE_IN_USE("PRODUCT_SERVICE_IN_USE", "服务项目已被商品引用，不能删除", 409),
    INVALID_SERVICE_QUERY("PRODUCT_INVALID_SERVICE_QUERY", "服务项目查询参数不合法", 400),
    SKU_CODE_ALREADY_EXISTS("PRODUCT_SKU_CODE_ALREADY_EXISTS", "商品 SKU 编码已存在", 409),
    SKU_DIMENSION_ALREADY_EXISTS("PRODUCT_SKU_DIMENSION_ALREADY_EXISTS", "相同国家、服务、运营商和币种的商品已存在", 409),
    SKU_NOT_FOUND("PRODUCT_SKU_NOT_FOUND", "商品 SKU 不存在", 404),
    SKU_STATE_CONFLICT("PRODUCT_SKU_STATE_CONFLICT", "商品 SKU 数据已发生变化，请刷新后重试", 409),
    INVALID_SKU_STATUS_TRANSITION("PRODUCT_INVALID_SKU_STATUS_TRANSITION", "不允许进行该商品 SKU 状态变更", 409),
    SKU_IN_USE("PRODUCT_SKU_IN_USE", "商品 SKU 已被订单引用，不能删除", 409),
    COUNTRY_NOT_AVAILABLE("PRODUCT_COUNTRY_NOT_AVAILABLE", "所选国家或地区当前不可用", 409),
    SERVICE_NOT_AVAILABLE("PRODUCT_SERVICE_NOT_AVAILABLE", "所选服务项目当前不可用", 409),
    INVALID_SKU_QUERY("PRODUCT_INVALID_SKU_QUERY", "商品 SKU 查询参数不合法", 400);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    ProductErrorCode(String code, String defaultMessage, int httpStatus) {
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
