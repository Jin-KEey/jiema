package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderOrderAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

interface JpaProviderOrderAttemptRepository extends JpaRepository<ProviderOrderAttempt, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select attempt from ProviderOrderAttempt attempt "
            + "where attempt.orderId = :orderId and attempt.sequenceNo = 1")
    Optional<ProviderOrderAttempt> findFirstByOrderIdForUpdate(@Param("orderId") Long orderId);
}
