package com.apistation.provider.internal.application;

public record SmsOrderFlowRunResult(
        int scanned,
        int completed,
        int waiting,
        int retryPending,
        int failed,
        int terminal,
        int errors) {
}
