package com.apistation.order.internal.infrastructure;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.order.internal.domain.OrderLockCandidate;
import com.apistation.order.internal.domain.SmsOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

interface JpaSmsOrderRepository
        extends JpaRepository<SmsOrder, Long>, JpaSpecificationExecutor<SmsOrder> {

    Optional<SmsOrder> findByOrderNo(String orderNo);

    @Query("select new com.apistation.order.internal.domain.OrderLockCandidate(" +
            "order.id, order.userId, order.orderNo) from SmsOrder order where order.orderNo = :orderNo")
    Optional<OrderLockCandidate> findLockCandidateByOrderNo(@Param("orderNo") String orderNo);

    Optional<SmsOrder> findByOrderNoAndUserId(String orderNo, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select order from SmsOrder order where order.orderNo = :orderNo and order.userId = :userId")
    Optional<SmsOrder> findOwnedForUpdate(
            @Param("orderNo") String orderNo,
            @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select order from SmsOrder order where order.id = :orderId")
    Optional<SmsOrder> findByIdForUpdate(@Param("orderId") Long orderId);

    @Query("""
            select new com.apistation.order.internal.domain.ExpiredOrderCandidate(
                order.id, order.userId, order.orderNo, order.expiresAt)
            from SmsOrder order
            where order.status in :statuses
              and order.expiresAt <= :deadline
              and (:cursorExpiresAt is null
                   or order.expiresAt > :cursorExpiresAt
                   or (order.expiresAt = :cursorExpiresAt and order.id > :cursorOrderId))
            order by order.expiresAt asc, order.id asc
            """)
    List<ExpiredOrderCandidate> findExpiredCandidates(
            @Param("statuses") List<OrderStatus> statuses,
            @Param("deadline") LocalDateTime deadline,
            @Param("cursorExpiresAt") LocalDateTime cursorExpiresAt,
            @Param("cursorOrderId") Long cursorOrderId,
            Pageable pageable);

    Optional<SmsOrder> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey);

    long countByUserIdAndProductSkuIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            Long userId,
            Long productSkuId,
            LocalDateTime from,
            LocalDateTime to);
}
