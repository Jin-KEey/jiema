package com.apistation.provider.api;

/** 供应商适配器公开支持的可选能力。 */
public record SmsProviderCapabilities(
        boolean cancellationSupported,
        boolean statusQuerySupported,
        boolean messagePollingSupported
) {
}
