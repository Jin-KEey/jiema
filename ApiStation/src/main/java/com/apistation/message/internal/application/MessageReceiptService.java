package com.apistation.message.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.message.api.ProtectedSensitiveText;
import com.apistation.message.api.ReceiveSmsCommand;
import com.apistation.message.api.ReceiveSmsResult;
import com.apistation.message.api.SmsMessageReceiver;
import com.apistation.message.internal.domain.SensitiveTextCipher;
import com.apistation.message.internal.domain.SmsNumberTarget;
import com.apistation.message.internal.domain.SmsNumberTargetRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class MessageReceiptService implements SmsMessageReceiver {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final SmsNumberTargetRepository numberRepository;
    private final SensitiveTextCipher sensitiveTextCipher;
    private final MessageReceiptProcessor processor;

    public MessageReceiptService(
            SmsNumberTargetRepository numberRepository,
            SensitiveTextCipher sensitiveTextCipher,
            MessageReceiptProcessor processor) {
        this.numberRepository = numberRepository;
        this.sensitiveTextCipher = sensitiveTextCipher;
        this.processor = processor;
    }

    @Override
    public ReceiveSmsResult receive(ReceiveSmsCommand command) {
        if (command == null) {
            throw new BusinessException(MessageErrorCode.INVALID_MESSAGE);
        }
        SmsNumberTarget target = numberRepository
                .findByProviderCodeAndExternalAllocationId(
                        command.providerCode(), command.externalAllocationId())
                .orElseThrow(() -> new BusinessException(MessageErrorCode.NUMBER_NOT_FOUND));
        LocalDateTime receivedAt = LocalDateTime.ofInstant(command.receivedAt(), BUSINESS_ZONE)
                .truncatedTo(ChronoUnit.MILLIS);
        LocalDateTime processedAt = LocalDateTime.now(BUSINESS_ZONE)
                .truncatedTo(ChronoUnit.MILLIS);
        if (receivedAt.isAfter(processedAt)) {
            throw new BusinessException(MessageErrorCode.INVALID_MESSAGE);
        }
        ProtectedSensitiveText protectedContent = sensitiveTextCipher.protect(command.content());
        ProtectedSensitiveText protectedCode = VerificationCodeExtractor.extract(command.content())
                .map(sensitiveTextCipher::protect)
                .orElse(null);
        ProtectedSmsMessage message = new ProtectedSmsMessage(
                command.providerCode(),
                command.externalAllocationId(),
                command.externalMessageId(),
                MessageDedupKeys.from(command.providerCode(), command.externalMessageId()),
                protectedContent.ciphertext(),
                protectedContent.keyVersion(),
                protectedContent.keyedHash(),
                protectedCode == null ? null : protectedCode.ciphertext(),
                protectedCode == null ? null : protectedCode.keyVersion(),
                receivedAt,
                processedAt);
        return processor.persist(target, message);
    }
}
