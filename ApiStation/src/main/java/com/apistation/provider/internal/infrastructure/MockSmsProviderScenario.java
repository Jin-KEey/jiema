package com.apistation.provider.internal.infrastructure;

/** 仅供开发和测试环境稳定复现的 Mock 供应商场景。 */
public enum MockSmsProviderScenario {
    SUCCESS,
    NO_STOCK,
    ACQUIRE_OUTCOME_UNKNOWN,
    QUERY_TIMEOUT,
    MESSAGE_TIMEOUT,
    CANCEL_OUTCOME_UNKNOWN,
    TEMPORARILY_UNAVAILABLE,
    UNKNOWN_ERROR
}
