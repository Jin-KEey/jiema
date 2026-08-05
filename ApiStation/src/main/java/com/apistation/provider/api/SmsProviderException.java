package com.apistation.provider.api;

import java.io.Serial;
import java.time.Duration;
import java.util.Optional;

/**
 * 供应商调用的稳定异常。
 *
 * <p>异常只携带本地失败类型和可选重试等待时间，不接受上游响应体、原始错误信息、凭据或 SDK 异常。</p>
 */
public final class SmsProviderException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String providerCode;
    private final SmsProviderFailureType failureType;
    private final Duration retryAfter;

    public SmsProviderException(
            String providerCode,
            SmsProviderFailureType failureType,
            Duration retryAfter
    ) {
        super(stableMessage(failureType));
        this.providerCode = SmsProviderContractRules.providerCode(providerCode);
        this.failureType = SmsProviderContractRules.required(failureType, "failureType");
        this.retryAfter = SmsProviderContractRules.positiveDuration(retryAfter, "retryAfter");
    }

    public String providerCode() {
        return providerCode;
    }

    public SmsProviderFailureType failureType() {
        return failureType;
    }

    public Optional<Duration> retryAfter() {
        return Optional.ofNullable(retryAfter);
    }

    private static String stableMessage(SmsProviderFailureType failureType) {
        SmsProviderFailureType checked = SmsProviderContractRules.required(failureType, "failureType");
        return "短信供应商调用失败: " + checked.name();
    }
}
