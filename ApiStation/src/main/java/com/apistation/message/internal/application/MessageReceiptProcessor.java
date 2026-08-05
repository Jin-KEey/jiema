package com.apistation.message.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.message.api.ReceiveSmsResult;
import com.apistation.message.internal.domain.SmsMessage;
import com.apistation.message.internal.domain.SmsMessageRepository;
import com.apistation.message.internal.domain.SmsNumberStatus;
import com.apistation.message.internal.domain.SmsNumberTarget;
import com.apistation.message.internal.domain.SmsNumberTargetRepository;
import com.apistation.order.api.OrderErrorCode;
import com.apistation.order.api.OrderMessageCompletion;
import com.apistation.order.api.OrderMessageCompletionCommand;
import com.apistation.order.api.OrderMessageCompletionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MessageReceiptProcessor {

    private static final Logger log = LoggerFactory.getLogger(MessageReceiptProcessor.class);

    private final SmsNumberTargetRepository numberRepository;
    private final SmsMessageRepository messageRepository;
    private final OrderMessageCompletion orderCompletion;

    public MessageReceiptProcessor(
            SmsNumberTargetRepository numberRepository,
            SmsMessageRepository messageRepository,
            OrderMessageCompletion orderCompletion) {
        this.numberRepository = numberRepository;
        this.messageRepository = messageRepository;
        this.orderCompletion = orderCompletion;
    }

    @Transactional
    public ReceiveSmsResult persist(
            SmsNumberTarget candidate,
            ProtectedSmsMessage message) {
        OrderMessageCompletionResult completion = completeOrder(candidate, message);
        SmsNumberTarget locked = numberRepository.findByIdForUpdate(candidate.numberId())
                .orElseThrow(() -> new BusinessException(MessageErrorCode.NUMBER_NOT_FOUND));
        validateTarget(candidate, locked, message);
        if (locked.status() != SmsNumberStatus.ALLOCATED
                && locked.status() != SmsNumberStatus.ACTIVE) {
            throw new BusinessException(MessageErrorCode.NUMBER_NOT_ACTIVE);
        }

        SmsMessage existing = messageRepository.findByDedupKey(message.dedupKey()).orElse(null);
        if (existing != null) {
            if (!matches(existing, locked, message)) {
                throw new BusinessException(MessageErrorCode.MESSAGE_CONFLICT);
            }
            return new ReceiveSmsResult(
                    locked.orderNo(), message.externalMessageId(), true, true, false);
        }

        SmsMessage stored = SmsMessage.received(
                locked.orderId(),
                locked.numberId(),
                locked.providerId(),
                message.externalMessageId(),
                message.dedupKey(),
                message.contentCiphertext(),
                message.contentKeyVersion(),
                message.contentHash(),
                message.verificationCodeCiphertext(),
                message.verificationCodeKeyVersion(),
                message.receivedAt(),
                message.processedAt());
        try {
            messageRepository.save(stored);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(MessageErrorCode.MESSAGE_CONFLICT);
        }

        log.info(
                "sms_message_stored order_no={} provider_code={} replayed=false order_completed_now={}",
                locked.orderNo(), locked.providerCode(), completion.completedNow());
        return new ReceiveSmsResult(
                locked.orderNo(), message.externalMessageId(), true, false, completion.completedNow());
    }

    private OrderMessageCompletionResult completeOrder(
            SmsNumberTarget target,
            ProtectedSmsMessage message) {
        try {
            return orderCompletion.complete(new OrderMessageCompletionCommand(
                    target.userId(),
                    target.orderNo(),
                    message.receivedAt(),
                    message.processedAt()));
        } catch (BusinessException exception) {
            if (exception.errorCode() == OrderErrorCode.ORDER_NOT_FOUND) {
                throw new BusinessException(MessageErrorCode.ORDER_NOT_FOUND);
            }
            if (exception.errorCode() == OrderErrorCode.ORDER_NOT_READY_FOR_MESSAGE) {
                throw new BusinessException(MessageErrorCode.ORDER_NOT_READY);
            }
            if (exception.errorCode() == OrderErrorCode.FUNDS_NOT_RESERVED
                    || exception.errorCode() == OrderErrorCode.FUNDS_STATE_CONFLICT) {
                throw new BusinessException(MessageErrorCode.FUNDS_CONFLICT);
            }
            throw exception;
        }
    }

    private static void validateTarget(
            SmsNumberTarget candidate,
            SmsNumberTarget locked,
            ProtectedSmsMessage message) {
        if (!candidate.numberId().equals(locked.numberId())
                || !candidate.orderId().equals(locked.orderId())
                || !candidate.userId().equals(locked.userId())
                || !candidate.providerId().equals(locked.providerId())
                || !candidate.providerCode().equals(locked.providerCode())
                || !candidate.externalAllocationId().equals(locked.externalAllocationId())
                || !candidate.orderNo().equals(locked.orderNo())
                || !message.providerCode().equals(locked.providerCode())
                || !message.externalAllocationId().equals(locked.externalAllocationId())) {
            throw new BusinessException(MessageErrorCode.MESSAGE_CONFLICT);
        }
    }

    private static boolean matches(
            SmsMessage existing,
            SmsNumberTarget target,
            ProtectedSmsMessage message) {
        return existing.orderId().equals(target.orderId())
                && existing.numberId().equals(target.numberId())
                && existing.providerId().equals(target.providerId())
                && existing.externalMessageId().equals(message.externalMessageId())
                && existing.contentHash().equals(message.contentHash())
                && existing.receivedAt().equals(message.receivedAt());
    }
}
