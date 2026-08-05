package com.apistation.message.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.api.CustomerSmsMessagePage;
import com.apistation.message.api.CustomerSmsMessageQuery;
import com.apistation.message.api.CustomerSmsMessageReader;
import com.apistation.message.api.CustomerSmsMessageView;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.message.internal.domain.EncryptedSmsMessageItem;
import com.apistation.message.internal.domain.EncryptedSmsMessagePage;
import com.apistation.message.internal.domain.SensitiveTextCipher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
public class CustomerSmsMessageQueryService implements CustomerSmsMessageReader {

    private final CustomerSmsMessageQueryLoader loader;
    private final SensitiveTextCipher cipher;

    public CustomerSmsMessageQueryService(
            CustomerSmsMessageQueryLoader loader,
            SensitiveTextCipher cipher) {
        this.loader = loader;
        this.cipher = cipher;
    }

    @Override
    public CustomerSmsMessagePage getOwned(CustomerSmsMessageQuery query) {
        NormalizedQuery normalized = normalize(query);
        EncryptedSmsMessagePage encrypted = loader.load(
                normalized.userId(),
                normalized.orderNo(),
                (long) normalized.page() * normalized.size(),
                normalized.size());
        List<CustomerSmsMessageView> items;
        try {
            items = encrypted.items().stream().map(this::decrypt).toList();
        } catch (IllegalStateException exception) {
            throw new BusinessException(MessageErrorCode.PROTECTION_UNAVAILABLE);
        }
        int totalPages = encrypted.totalElements() == 0
                ? 0
                : (int) Math.min(
                        Integer.MAX_VALUE,
                        (encrypted.totalElements() + normalized.size() - 1) / normalized.size());
        return new CustomerSmsMessagePage(
                items,
                normalized.page(),
                normalized.size(),
                encrypted.totalElements(),
                totalPages);
    }

    private CustomerSmsMessageView decrypt(EncryptedSmsMessageItem message) {
        String content = cipher.decrypt(
                message.contentCiphertext(), message.contentKeyVersion());
        String verificationCode = message.verificationCodeCiphertext() == null
                ? null
                : cipher.decrypt(
                        message.verificationCodeCiphertext(),
                        message.verificationCodeKeyVersion());
        return new CustomerSmsMessageView(content, verificationCode, message.receivedAt());
    }

    private static NormalizedQuery normalize(CustomerSmsMessageQuery query) {
        if (query == null
                || query.userId() == null || query.userId() <= 0
                || query.orderNo() == null || query.orderNo().isBlank()
                || query.page() < 0 || query.size() < 1 || query.size() > 100) {
            throw new BusinessException(MessageErrorCode.INVALID_QUERY);
        }
        String orderNo = query.orderNo().strip();
        if (orderNo.length() > 64) {
            throw new BusinessException(MessageErrorCode.INVALID_QUERY);
        }
        return new NormalizedQuery(
                query.userId(),
                orderNo.toUpperCase(Locale.ROOT),
                query.page(),
                query.size());
    }

    private record NormalizedQuery(Long userId, String orderNo, int page, int size) {
    }
}
