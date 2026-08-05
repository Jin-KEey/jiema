package com.apistation.provider.api;

/** 与具体供应商状态码无关的号码申请状态。 */
public enum SmsAllocationStatus {
    PENDING,
    ACTIVE,
    COMPLETED,
    CANCELLED,
    EXPIRED,
    FAILED
}
