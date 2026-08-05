package com.apistation.order.internal.infrastructure;

import com.apistation.order.internal.domain.SmsOrderStatusLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

interface JpaSmsOrderStatusLogRepository extends JpaRepository<SmsOrderStatusLog, Long> {

    Page<SmsOrderStatusLog> findAllByOrderId(Long orderId, Pageable pageable);
}
