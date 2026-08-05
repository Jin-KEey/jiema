package com.apistation.order.internal.application;

public record OrderTimeoutRunResult(int scanned, int expired, int skipped, int failed) {

    public OrderTimeoutRunResult {
        if (scanned < 0 || expired < 0 || skipped < 0 || failed < 0
                || scanned != expired + skipped + failed) {
            throw new IllegalArgumentException("invalid timeout run counters");
        }
    }
}
