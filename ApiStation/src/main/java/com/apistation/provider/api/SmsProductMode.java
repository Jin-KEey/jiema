package com.apistation.provider.api;

/** Stable provider-facing protocol selector, independent of catalog internals. */
public enum SmsProductMode {
    VERIFICATION_CODE,
    GENERAL_SMS
}
