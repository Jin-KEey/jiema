package com.apistation.provider.internal.application;

import com.apistation.provider.api.SmsProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Objects;

/** Fails closed unless Spring can select one adapter, including an explicit {@code @Primary} override. */
@Component
public final class SmsProviderRegistry {

    private final ObjectProvider<SmsProvider> providers;

    public SmsProviderRegistry(ObjectProvider<SmsProvider> providers) {
        this.providers = Objects.requireNonNull(providers, "providers must not be null");
    }

    public SmsProvider requireSingleProvider() {
        SmsProvider provider = providers.getIfUnique();
        if (provider == null) {
            throw new IllegalStateException("exactly one SMS provider adapter must be active");
        }
        return provider;
    }
}
