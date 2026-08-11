package com.apistation.order.internal.infrastructure;

import com.apistation.order.api.OrderStatus;
import com.apistation.order.internal.domain.ExpiredOrderCandidate;
import com.apistation.order.internal.domain.OrderLockCandidate;
import com.apistation.order.internal.domain.OrderTimeoutCursor;
import com.apistation.order.internal.domain.SmsOrder;
import com.apistation.order.internal.domain.SmsOrderRepository;
import com.apistation.order.internal.domain.SmsOrderSearchCriteria;
import com.apistation.order.internal.domain.SmsOrderSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
class SmsOrderRepositoryAdapter implements SmsOrderRepository {

    private static final List<OrderStatus> EXPIRABLE_STATUSES = List.of(
            OrderStatus.CREATED,
            OrderStatus.ALLOCATING,
            OrderStatus.NUMBER_ALLOCATED,
            OrderStatus.WAITING_MESSAGE);

    private final JpaSmsOrderRepository jpaRepository;

    SmsOrderRepositoryAdapter(JpaSmsOrderRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Optional<SmsOrder> findByOrderNo(String orderNo) {
        return jpaRepository.findByOrderNo(orderNo);
    }

    @Override
    public Optional<OrderLockCandidate> findLockCandidateByOrderNo(String orderNo) {
        return jpaRepository.findLockCandidateByOrderNo(orderNo);
    }

    @Override
    public Optional<SmsOrder> findByOrderNoAndUserId(String orderNo, Long userId) {
        return jpaRepository.findByOrderNoAndUserId(orderNo, userId);
    }

    @Override
    public Optional<SmsOrder> findOwnedForUpdate(String orderNo, Long userId) {
        return jpaRepository.findOwnedForUpdate(orderNo, userId);
    }

    @Override
    public Optional<SmsOrder> findByIdForUpdate(Long orderId) {
        return jpaRepository.findByIdForUpdate(orderId);
    }

    @Override
    public Optional<SmsOrder> findByUserIdAndIdempotencyKey(Long userId, String idempotencyKey) {
        return jpaRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
    }

    @Override
    public long countCreatedBetween(
            Long userId,
            Long productSkuId,
            LocalDateTime from,
            LocalDateTime to) {
        return jpaRepository.countByUserIdAndProductSkuIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                userId, productSkuId, from, to);
    }

    @Override
    public List<ExpiredOrderCandidate> findExpiredActiveCandidates(
            LocalDateTime deadline,
            OrderTimeoutCursor cursor,
            int limit) {
        LocalDateTime cursorExpiresAt = cursor == null ? null : cursor.expiresAt();
        Long cursorOrderId = cursor == null ? 0L : cursor.orderId();
        return jpaRepository.findExpiredCandidates(
                EXPIRABLE_STATUSES,
                deadline,
                cursorExpiresAt,
                cursorOrderId,
                PageRequest.of(0, limit));
    }

    @Override
    public SmsOrder save(SmsOrder order) {
        return jpaRepository.saveAndFlush(order);
    }

    @Override
    public SmsOrderSearchResult search(SmsOrderSearchCriteria criteria, int page, int size) {
        Specification<SmsOrder> specification = Specification.unrestricted();
        if (criteria.userId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("userId"), criteria.userId()));
        }
        if (criteria.productSkuId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("productSkuId"), criteria.productSkuId()));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.orderNo() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("orderNo"), criteria.orderNo()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + escapeLike(criteria.keyword().toLowerCase(Locale.ROOT)) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.<String>get("orderNo")), pattern, '\\'),
                        builder.like(builder.lower(root.<String>get("countryCodeSnapshot")), pattern, '\\'),
                        builder.like(builder.lower(root.<String>get("serviceCodeSnapshot")), pattern, '\\'),
                        builder.like(builder.lower(root.<String>get("skuNameSnapshot")), pattern, '\\'),
                        builder.like(builder.lower(root.<String>get("receptionKeyword")), pattern, '\\')));
        }
        if (criteria.createdFrom() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.greaterThanOrEqualTo(root.get("createdAt"), criteria.createdFrom()));
        }
        if (criteria.createdTo() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.lessThan(root.get("createdAt"), criteria.createdTo()));
        }
        if (criteria.visibleCreatedAfter() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.greaterThan(root.get("createdAt"), criteria.visibleCreatedAfter()));
        }
        if (criteria.visibleExpiresAfter() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.greaterThan(root.get("expiresAt"), criteria.visibleExpiresAfter()));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<SmsOrder> result = jpaRepository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new SmsOrderSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }
}
