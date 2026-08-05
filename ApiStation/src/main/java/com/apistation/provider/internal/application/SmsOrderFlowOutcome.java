package com.apistation.provider.internal.application;

public enum SmsOrderFlowOutcome {
    COMPLETED,
    WAITING_MESSAGE,
    RETRY_PENDING,
    FAILED,
    TERMINAL
}
