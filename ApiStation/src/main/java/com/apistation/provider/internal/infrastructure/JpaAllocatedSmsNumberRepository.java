package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.AllocatedSmsNumber;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

interface JpaAllocatedSmsNumberRepository extends JpaRepository<AllocatedSmsNumber, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select number from AllocatedSmsNumber number where number.orderId = :orderId")
    Optional<AllocatedSmsNumber> findByOrderIdForUpdate(@Param("orderId") Long orderId);
}
