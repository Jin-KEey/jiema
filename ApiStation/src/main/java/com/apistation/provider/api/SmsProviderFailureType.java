package com.apistation.provider.api;

/**
 * 与具体供应商错误码无关的稳定失败类型。
 *
 * <p>{@link #TIMEOUT} 用于可安全重试的读取类超时；创建或取消操作在超时后无法确认结果时，
 * 必须使用 {@link #OUTCOME_UNKNOWN}，先查询对账，避免重复分配或重复释放。</p>
 */
public enum SmsProviderFailureType {
    INVALID_REQUEST(SmsProviderRetryDisposition.DO_NOT_RETRY),
    AUTHENTICATION_FAILED(SmsProviderRetryDisposition.DO_NOT_RETRY),
    PRODUCT_UNSUPPORTED(SmsProviderRetryDisposition.TRY_ANOTHER_PROVIDER),
    NO_STOCK(SmsProviderRetryDisposition.TRY_ANOTHER_PROVIDER),
    RATE_LIMITED(SmsProviderRetryDisposition.RETRY_SAME_PROVIDER),
    TIMEOUT(SmsProviderRetryDisposition.RETRY_SAME_PROVIDER),
    OUTCOME_UNKNOWN(SmsProviderRetryDisposition.RECONCILE_FIRST),
    TEMPORARILY_UNAVAILABLE(SmsProviderRetryDisposition.RETRY_SAME_PROVIDER),
    INVALID_RESPONSE(SmsProviderRetryDisposition.RECONCILE_FIRST),
    ALLOCATION_NOT_FOUND(SmsProviderRetryDisposition.DO_NOT_RETRY),
    UNSUPPORTED_OPERATION(SmsProviderRetryDisposition.DO_NOT_RETRY),
    CONFLICT(SmsProviderRetryDisposition.RECONCILE_FIRST),
    UNKNOWN(SmsProviderRetryDisposition.RECONCILE_FIRST);

    private final SmsProviderRetryDisposition retryDisposition;

    SmsProviderFailureType(SmsProviderRetryDisposition retryDisposition) {
        this.retryDisposition = retryDisposition;
    }

    public SmsProviderRetryDisposition retryDisposition() {
        return retryDisposition;
    }

    public boolean retryable() {
        return retryDisposition.retryable();
    }
}
