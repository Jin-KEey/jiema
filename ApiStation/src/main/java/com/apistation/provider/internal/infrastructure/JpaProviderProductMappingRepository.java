package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderProductMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

interface JpaProviderProductMappingRepository extends JpaRepository<ProviderProductMapping, Long> {

    @Query("select mapping from ProviderProductMapping mapping "
            + "where mapping.providerId = :providerId "
            + "and mapping.productSkuId = :productSkuId "
            + "and mapping.status = 'ACTIVE' "
            + "order by mapping.routePriority asc, mapping.id asc")
    List<ProviderProductMapping> findActiveByProviderAndSku(
            @Param("providerId") Long providerId,
            @Param("productSkuId") Long productSkuId);
}
