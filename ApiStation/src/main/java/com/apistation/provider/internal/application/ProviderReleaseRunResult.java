package com.apistation.provider.internal.application;

public record ProviderReleaseRunResult(
        int scanned,
        int released,
        int outcomeUnknown,
        int failed,
        int skipped,
        int errors) {
}
