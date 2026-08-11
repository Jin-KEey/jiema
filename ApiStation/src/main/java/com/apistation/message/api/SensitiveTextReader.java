package com.apistation.message.api;

/** Reads protected text only inside an authenticated, server-side workflow. */
public interface SensitiveTextReader {

    String decrypt(String ciphertext, String keyVersion);
}
