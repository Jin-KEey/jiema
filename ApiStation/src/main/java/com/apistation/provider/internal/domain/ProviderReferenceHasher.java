package com.apistation.provider.internal.domain;

public interface ProviderReferenceHasher {

    String hash(String providerCode, String externalAllocationId);
}
