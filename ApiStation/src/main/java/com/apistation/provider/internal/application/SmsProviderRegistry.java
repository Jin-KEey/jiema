package com.apistation.provider.internal.application;

import com.apistation.provider.api.SmsProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Fails closed unless Spring can select one adapter, including an explicit {@code @Primary} override. */
@Component
public final class SmsProviderRegistry {

    private final ObjectProvider<SmsProvider> providers;

    public SmsProviderRegistry(ObjectProvider<SmsProvider> providers) {
        this.providers = Objects.requireNonNull(providers, "providers must not be null");
    }

    public SmsProvider requireSingleProvider() {
        List<SmsProvider> available = providers();
        if (available.size() != 1) {
            throw new IllegalStateException("exactly one SMS provider adapter must be active");
        }
        return available.getFirst();
    }

    public SmsProvider requireProvider(String providerCode) {
        String requiredCode = Objects.requireNonNull(
                providerCode, "providerCode must not be null");
        return providers().stream()
                .filter(provider -> requiredCode.equals(provider.providerCode()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("SMS provider adapter is unavailable"));
    }

    public List<SmsProvider> providers() {
        List<SmsProvider> available = providers.orderedStream().toList();
        Set<String> codes = available.stream()
                .map(SmsProvider::providerCode)
                .collect(Collectors.toSet());
        if (codes.size() == available.size()) {
            return List.copyOf(available);
        }

        SmsProvider primary;
        try {
            primary = providers.getObject();
        } catch (RuntimeException exception) {
            throw new IllegalStateException("SMS provider adapter codes must be unique", exception);
        }
        Map<String, SmsProvider> selected = new LinkedHashMap<>();
        for (SmsProvider provider : available) {
            SmsProvider existing = selected.putIfAbsent(provider.providerCode(), provider);
            if (existing == null) {
                continue;
            }
            if (provider == primary) {
                selected.put(provider.providerCode(), provider);
            } else if (existing != primary) {
                throw new IllegalStateException("SMS provider adapter codes must be unique");
            }
        }
        return List.copyOf(selected.values());
    }

    public Set<String> providerCodes() {
        return providers().stream()
                .map(SmsProvider::providerCode)
                .collect(Collectors.toUnmodifiableSet());
    }
}
