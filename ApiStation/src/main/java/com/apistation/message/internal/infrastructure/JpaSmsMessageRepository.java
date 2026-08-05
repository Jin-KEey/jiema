package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.SmsMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface JpaSmsMessageRepository extends JpaRepository<SmsMessage, Long> {

    Optional<SmsMessage> findByDedupKey(String dedupKey);
}
