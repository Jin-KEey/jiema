package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface JpaProviderRecordRepository extends JpaRepository<ProviderRecord, Long> {

    Optional<ProviderRecord> findByProviderCode(String providerCode);
}
