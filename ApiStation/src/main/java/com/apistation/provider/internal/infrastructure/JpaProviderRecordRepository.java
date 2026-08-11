package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

interface JpaProviderRecordRepository extends JpaRepository<ProviderRecord, Long> {

    Optional<ProviderRecord> findByProviderCode(String providerCode);

    List<ProviderRecord> findAllByOrderByPriorityAscIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select provider from ProviderRecord provider order by provider.priority asc, provider.id asc")
    List<ProviderRecord> findAllForUpdate();
}
