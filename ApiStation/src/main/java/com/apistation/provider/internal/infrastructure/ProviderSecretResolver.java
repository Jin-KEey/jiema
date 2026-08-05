package com.apistation.provider.internal.infrastructure;

interface ProviderSecretResolver {

    ResolvedProviderSecret resolve(ProviderSecretReference reference);
}
