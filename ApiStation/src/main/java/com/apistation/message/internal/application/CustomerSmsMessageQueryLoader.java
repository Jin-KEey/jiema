package com.apistation.message.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.internal.domain.EncryptedSmsMessagePage;
import com.apistation.message.internal.domain.SmsMessageQueryRepository;
import com.apistation.order.api.OrderErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerSmsMessageQueryLoader {

    private final SmsMessageQueryRepository queryRepository;

    public CustomerSmsMessageQueryLoader(SmsMessageQueryRepository queryRepository) {
        this.queryRepository = queryRepository;
    }

    @Transactional(readOnly = true)
    public EncryptedSmsMessagePage load(
            Long userId,
            String orderNo,
            long offset,
            int limit) {
        if (!queryRepository.ownedOrderExists(userId, orderNo)) {
            throw new BusinessException(OrderErrorCode.ORDER_NOT_FOUND);
        }
        return queryRepository.findOwned(userId, orderNo, offset, limit);
    }
}
