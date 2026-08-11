package com.apistation.provider.api;

import com.apistation.common.api.error.ErrorCode;

public enum ProviderErrorCode implements ErrorCode {

    PROVIDER_NOT_FOUND("PROVIDER_NOT_FOUND", "供应商不存在", 404),
    PROVIDER_NOT_AVAILABLE("PROVIDER_NOT_AVAILABLE", "供应商适配器当前不可用", 409),
    PROVIDER_STATUS_CONFLICT("PROVIDER_STATUS_CONFLICT", "供应商状态已变化，请刷新后重试", 409),
    INVALID_PROVIDER_STATUS_CHANGE("INVALID_PROVIDER_STATUS_CHANGE", "供应商状态变更参数无效", 400),
    PROVIDER_MAPPING_NOT_FOUND("PROVIDER_MAPPING_NOT_FOUND", "供应商商品映射不存在", 404),
    PROVIDER_MAPPING_SKU_NOT_FOUND("PROVIDER_MAPPING_SKU_NOT_FOUND", "商品 SKU 不存在", 404),
    PROVIDER_MAPPING_STATE_CONFLICT("PROVIDER_MAPPING_STATE_CONFLICT", "供应商商品映射已变化，请刷新后重试", 409),
    PROVIDER_MAPPING_DUPLICATE("PROVIDER_MAPPING_DUPLICATE", "该供应商商品已有生效映射", 409),
    INVALID_PROVIDER_MAPPING("INVALID_PROVIDER_MAPPING", "供应商商品映射参数无效", 400),
    PROVIDER_CATALOG_UNAVAILABLE("PROVIDER_CATALOG_UNAVAILABLE", "供应商商品目录当前不可用", 503);

    private final String code;
    private final String defaultMessage;
    private final int httpStatus;

    ProviderErrorCode(String code, String defaultMessage, int httpStatus) {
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
