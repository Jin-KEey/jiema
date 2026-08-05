package com.apistation.provider.internal.infrastructure;

/** 供应商凭据配置或解析失败；消息固定且不得包含秘密、引用名或原始配置值。 */
public final class ProviderCredentialException extends IllegalStateException {

    private ProviderCredentialException(String message) {
        super(message);
    }

    static ProviderCredentialException invalidConfiguration() {
        return new ProviderCredentialException("provider credential configuration is invalid");
    }

    static ProviderCredentialException unavailable() {
        return new ProviderCredentialException("provider credential is unavailable");
    }

    static ProviderCredentialException reservedSecretReuse() {
        return new ProviderCredentialException("provider credential reuses a reserved secret");
    }

    static ProviderCredentialException unknownVersion() {
        return new ProviderCredentialException("provider credential version is unavailable");
    }
}
