package com.apistation.order.internal.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SmsOrderRepository {

    Optional<SmsOrder> findByOrderNo(String orderNo);

    Optional<OrderLockCandidate> findLockCandidateByOrderNo(String orderNo);

    Optional<SmsOrder> findByOrderNoAndUserId(String orderNo, Long userId);

    Optional<SmsOrder> findOwnedForUpdate(String orderNo, Long userId);

    Optional<SmsOrder> findByIdForUpdate(Long orderId);

    Optional<SmsOrder> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    long countCreatedBetween(Long userId, Long productSkuId, LocalDateTime from, LocalDateTime to);

    List<ExpiredOrderCandidate> findExpiredActiveCandidates(
            LocalDateTime deadline,
            OrderTimeoutCursor cursor,
            int limit);

    SmsOrder save(SmsOrder order);

    SmsOrderSearchResult search(SmsOrderSearchCriteria criteria, int page, int size);
}
