package com.apistation.provider.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.common.api.visibility.CustomerDataVisibilityPolicy;
import com.apistation.message.api.CustomerSmsMessageQuery;
import com.apistation.message.api.CustomerSmsMessageReader;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.provider.api.CustomerSmsMessagePage;
import com.apistation.provider.api.CustomerSmsMessageView;
import com.apistation.provider.api.CustomerOrderReceptionView;
import com.apistation.provider.api.CustomerSmsNumberReader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Locale;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class CustomerOrderReceptionQueryService {

    private final CustomerSmsNumberReader numberReader;
    private final CustomerSmsMessageReader messageReader;
    private final Clock clock;

    @Autowired
    public CustomerOrderReceptionQueryService(
            CustomerSmsNumberReader numberReader,
            CustomerSmsMessageReader messageReader) {
        this(numberReader, messageReader, Clock.systemDefaultZone());
    }

    public CustomerOrderReceptionQueryService(
            CustomerSmsNumberReader numberReader,
            CustomerSmsMessageReader messageReader,
            Clock clock) {
        this.numberReader = numberReader;
        this.messageReader = messageReader;
        this.clock = clock;
    }

    public CustomerOrderReceptionView getMine(
            Long userId,
            String orderNo,
            int page,
            int size) {
        if (userId == null || userId <= 0 || page < 0 || size < 1 || size > 100) {
            throw new BusinessException(MessageErrorCode.INVALID_QUERY);
        }
        String normalizedOrderNo = normalizeOrderNo(orderNo);
        LocalDateTime now = LocalDateTime.now(clock);
        var number = numberReader.getOwned(
                userId,
                normalizedOrderNo,
                CustomerDataVisibilityPolicy.createdAfter(now),
                now).orElse(null);
        if (number == null) {
            return new CustomerOrderReceptionView(
                    normalizedOrderNo,
                    null,
                    null,
                    null,
                    null,
                    null,
                    new CustomerSmsMessagePage(List.of(), page, size, 0, 0));
        }
        var source = messageReader.getOwned(
                new CustomerSmsMessageQuery(userId, normalizedOrderNo, page, size));
        CustomerSmsMessagePage messages = new CustomerSmsMessagePage(
                source.items().stream()
                        .map(item -> new CustomerSmsMessageView(
                                item.content(), item.verificationCode(), item.receivedAt()))
                        .toList(),
                source.page(),
                source.size(),
                source.totalElements(),
                source.totalPages());
        return new CustomerOrderReceptionView(
                normalizedOrderNo,
                number.phoneNumber(),
                number.phoneNumberMasked(),
                number.numberStatus(),
                number.allocatedAt(),
                number.expiresAt(),
                messages);
    }

    private static String normalizeOrderNo(String value) {
        if (value == null || value.isBlank()) {
            throw new BusinessException(MessageErrorCode.INVALID_QUERY);
        }
        String normalized = value.strip();
        if (normalized.length() > 64) {
            throw new BusinessException(MessageErrorCode.INVALID_QUERY);
        }
        return normalized.toUpperCase(Locale.ROOT);
    }
}
