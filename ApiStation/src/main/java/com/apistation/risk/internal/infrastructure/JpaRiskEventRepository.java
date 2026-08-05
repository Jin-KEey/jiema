package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.domain.RiskEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

interface JpaRiskEventRepository extends JpaRepository<RiskEvent, Long>, JpaSpecificationExecutor<RiskEvent> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select event from RiskEvent event where event.eventNo = :eventNo")
    Optional<RiskEvent> findByEventNoForUpdate(String eventNo);
}
