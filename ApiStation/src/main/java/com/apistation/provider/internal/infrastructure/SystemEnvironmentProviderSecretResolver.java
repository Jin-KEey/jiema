package com.apistation.provider.internal.infrastructure;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;

final class SystemEnvironmentProviderSecretResolver implements ProviderSecretResolver {

    private static final int MIN_SECRET_LENGTH = 16;
    private static final int MAX_SECRET_LENGTH = 16_384;
    private static final List<String> RESERVED_SECRET_VARIABLES = List.of(
            "DB_PASSWORD",
            "REDIS_PASSWORD",
            "APISTATION_MESSAGE_PROTECTION_ENCRYPTION_KEY");

    private final Function<String, String> environmentReader;

    SystemEnvironmentProviderSecretResolver() {
        this(System::getenv);
    }

    SystemEnvironmentProviderSecretResolver(Function<String, String> environmentReader) {
        this.environmentReader = Objects.requireNonNull(
                environmentReader, "environmentReader must not be null");
    }

    @Override
    public ResolvedProviderSecret resolve(ProviderSecretReference reference) {
        Objects.requireNonNull(reference, "reference must not be null");
        String value = environmentReader.apply(reference.environmentVariable());
        if (!isValid(value)) {
            throw ProviderCredentialException.unavailable();
        }
        for (String variable : RESERVED_SECRET_VARIABLES) {
            String reservedValue = environmentReader.apply(variable);
            if (reservedValue != null && !reservedValue.isEmpty() && value.equals(reservedValue)) {
                throw ProviderCredentialException.reservedSecretReuse();
            }
        }
        return new ResolvedProviderSecret(reference.version(), value.toCharArray());
    }

    private static boolean isValid(String value) {
        if (value == null
                || value.isBlank()
                || value.length() < MIN_SECRET_LENGTH
                || value.length() > MAX_SECRET_LENGTH) {
            return false;
        }
        return value.indexOf('\0') < 0;
    }
}
