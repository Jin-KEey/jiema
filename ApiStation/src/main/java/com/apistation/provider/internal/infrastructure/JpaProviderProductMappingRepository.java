package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderProductMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface JpaProviderProductMappingRepository extends JpaRepository<ProviderProductMapping, Long> {

    @Query("select mapping from ProviderProductMapping mapping "
            + "where mapping.providerId = :providerId "
            + "and mapping.productSkuId = :productSkuId "
            + "and mapping.status = 'ACTIVE' "
            + "order by mapping.routePriority asc, mapping.id asc")
    List<ProviderProductMapping> findActiveByProviderAndSku(
            @Param("providerId") Long providerId,
            @Param("productSkuId") Long productSkuId);

    @Query("select mapping from ProviderProductMapping mapping "
            + "where mapping.productSkuId = :productSkuId "
            + "and mapping.status = 'ACTIVE' "
            + "order by mapping.routePriority asc, mapping.id asc")
    List<ProviderProductMapping> findActiveBySku(
            @Param("productSkuId") Long productSkuId);

    List<ProviderProductMapping> findByProductSkuIdOrderByRoutePriorityAscIdAsc(Long productSkuId);

    Optional<ProviderProductMapping> findById(Long mappingId);

    @Query("select count(mapping) > 0 from ProviderProductMapping mapping "
            + "where mapping.providerId = :providerId "
            + "and mapping.productSkuId = :productSkuId "
            + "and mapping.externalProductCode = :externalProductCode "
            + "and (:excludingId is null or mapping.id <> :excludingId)")
    boolean existsByProviderSkuAndExternalCode(
            @Param("providerId") Long providerId,
            @Param("productSkuId") Long productSkuId,
            @Param("externalProductCode") String externalProductCode,
            @Param("excludingId") Long excludingId);
}
