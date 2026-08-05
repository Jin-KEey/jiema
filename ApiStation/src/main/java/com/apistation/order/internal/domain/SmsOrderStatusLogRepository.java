package com.apistation.order.internal.domain;

public interface SmsOrderStatusLogRepository {

    SmsOrderStatusLog save(SmsOrderStatusLog statusLog);

    SmsOrderStatusLogSearchResult findByOrderId(Long orderId, int page, int size);
}
