package com.apistation.message.internal.domain;

public interface SmsMessageQueryRepository {

    boolean ownedOrderExists(Long userId, String orderNo);

    EncryptedSmsMessagePage findOwned(
            Long userId,
            String orderNo,
            long offset,
            int limit);
}
