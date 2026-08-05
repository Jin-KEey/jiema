package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.SmsMessage;
import com.apistation.message.internal.domain.SmsMessageRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class SmsMessageRepositoryAdapter implements SmsMessageRepository {

    private final JpaSmsMessageRepository jpaRepository;

    SmsMessageRepositoryAdapter(JpaSmsMessageRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Optional<SmsMessage> findByDedupKey(String dedupKey) {
        return jpaRepository.findByDedupKey(dedupKey);
    }

    @Override
    public SmsMessage save(SmsMessage message) {
        return jpaRepository.saveAndFlush(message);
    }
}
