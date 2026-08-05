package com.apistation.provider.internal.application;

final class ProviderProductMappingUnavailableException extends RuntimeException {

    ProviderProductMappingUnavailableException() {
        super("provider product mapping is unavailable", null, false, false);
    }
}
