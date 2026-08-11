package com.apistation.provider.api;

import java.time.LocalDateTime;
import java.util.Optional;

public interface CustomerSmsNumberReader {

    Optional<CustomerSmsNumberView> getOwned(
            Long userId,
            String orderNo,
            LocalDateTime messageReceivedAfter,
            LocalDateTime visibleAt);
}
