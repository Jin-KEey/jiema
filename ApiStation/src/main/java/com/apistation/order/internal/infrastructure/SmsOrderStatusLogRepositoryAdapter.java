package com.apistation.order.internal.infrastructure;

import com.apistation.order.internal.domain.SmsOrderStatusLog;
import com.apistation.order.internal.domain.SmsOrderStatusLogRepository;
import com.apistation.order.internal.domain.SmsOrderStatusLogSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

@Repository
class SmsOrderStatusLogRepositoryAdapter implements SmsOrderStatusLogRepository {

    private final JpaSmsOrderStatusLogRepository jpaRepository;

    SmsOrderStatusLogRepositoryAdapter(JpaSmsOrderStatusLogRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public SmsOrderStatusLog save(SmsOrderStatusLog statusLog) {
        return jpaRepository.saveAndFlush(statusLog);
    }

    @Override
    public SmsOrderStatusLogSearchResult findByOrderId(Long orderId, int page, int size) {
        Sort sort = Sort.by(Sort.Direction.ASC, "createdAt")
                .and(Sort.by(Sort.Direction.ASC, "id"));
        Page<SmsOrderStatusLog> result = jpaRepository.findAllByOrderId(
                orderId, PageRequest.of(page, size, sort));
        return new SmsOrderStatusLogSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
