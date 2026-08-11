package com.apistation.provider.internal.application;

import com.apistation.provider.api.SmsProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SmsProviderRegistryTests {

    @Test
    void primaryBeanOverridesSameCodeDecoratorWithoutHidingOtherProviders() {
        SmsProvider original = provider("MOCK");
        SmsProvider primary = provider("MOCK");
        SmsProvider luban = provider("LUBAN");
        ObjectProvider<SmsProvider> objectProvider = objectProvider(original, primary, luban);
        when(objectProvider.getObject()).thenReturn(primary);

        List<SmsProvider> providers = new SmsProviderRegistry(objectProvider).providers();

        assertEquals(2, providers.size());
        assertSame(primary, providers.getFirst());
        assertSame(luban, providers.get(1));
    }

    @Test
    void unresolvedDuplicateCodesFailClosed() {
        SmsProvider first = provider("DUPLICATE");
        SmsProvider second = provider("DUPLICATE");
        ObjectProvider<SmsProvider> objectProvider = objectProvider(first, second);
        when(objectProvider.getObject()).thenThrow(new IllegalStateException("no primary"));

        assertThrows(IllegalStateException.class,
                () -> new SmsProviderRegistry(objectProvider).providers());
    }

    @SafeVarargs
    private static ObjectProvider<SmsProvider> objectProvider(SmsProvider... providers) {
        @SuppressWarnings("unchecked")
        ObjectProvider<SmsProvider> objectProvider = mock(ObjectProvider.class);
        when(objectProvider.orderedStream()).thenReturn(Stream.of(providers));
        return objectProvider;
    }

    private static SmsProvider provider(String code) {
        SmsProvider provider = mock(SmsProvider.class);
        when(provider.providerCode()).thenReturn(code);
        return provider;
    }
}
