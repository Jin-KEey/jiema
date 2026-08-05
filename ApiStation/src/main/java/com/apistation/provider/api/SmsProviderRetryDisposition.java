package com.apistation.provider.api;

/**
 * 调用失败后的稳定处置分类。
 *
 * <p>{@link #RECONCILE_FIRST} 表示结果可能不确定，必须先查询供应商状态，不能直接重复创建。</p>
 */
public enum SmsProviderRetryDisposition {
    DO_NOT_RETRY(false),
    RETRY_SAME_PROVIDER(true),
    TRY_ANOTHER_PROVIDER(true),
    RECONCILE_FIRST(false);

    private final boolean retryable;

    SmsProviderRetryDisposition(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
