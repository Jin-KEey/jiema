package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderReferenceHasher;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HexFormat;

final class LubanProviderReferenceHasher implements ProviderReferenceHasher {

    private final ProviderCredentialVault credentialVault;

    LubanProviderReferenceHasher(ProviderCredentialVault credentialVault) {
        this.credentialVault = credentialVault;
    }

    @Override
    public String hash(String providerCode, String externalAllocationId) {
        return credentialVault.useActiveSecret(secret -> hmac(secret, providerCode, externalAllocationId));
    }

    private static String hmac(char[] secret, String providerCode, String externalAllocationId) {
        byte[] key = utf8(secret);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            mac.update(providerCode.getBytes(StandardCharsets.UTF_8));
            mac.update((byte) 0);
            return HexFormat.of().formatHex(
                    mac.doFinal(externalAllocationId.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("HmacSHA256 is unavailable");
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private static byte[] utf8(char[] value) {
        ByteBuffer encoded = StandardCharsets.UTF_8.encode(CharBuffer.wrap(value));
        byte[] bytes = new byte[encoded.remaining()];
        encoded.get(bytes);
        if (encoded.hasArray()) {
            Arrays.fill(encoded.array(), (byte) 0);
        }
        return bytes;
    }
}
