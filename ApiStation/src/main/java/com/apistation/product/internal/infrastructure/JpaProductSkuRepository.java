package com.apistation.product.internal.infrastructure;

import com.apistation.product.internal.domain.ProductSku;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

interface JpaProductSkuRepository
        extends JpaRepository<ProductSku, Long>, JpaSpecificationExecutor<ProductSku> {

    boolean existsBySkuCode(String skuCode);

    boolean existsByCountry_IdAndServiceProject_IdAndOperatorCodeAndCurrency(
            Long countryId,
            Long serviceId,
            String operatorCode,
            String currency);

    Optional<ProductSku> findByIdAndDeletedFalse(Long id);

    Optional<ProductSku> findByIdAndDeletedTrue(Long id);

    Optional<ProductSku> findBySkuCodeAndDeletedFalse(String skuCode);
}
