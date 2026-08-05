package com.apistation.message.internal.domain;

import java.util.Optional;

public interface SmsMessageRepository {

    Optional<SmsMessage> findByDedupKey(String dedupKey);

    SmsMessage save(SmsMessage message);
}
