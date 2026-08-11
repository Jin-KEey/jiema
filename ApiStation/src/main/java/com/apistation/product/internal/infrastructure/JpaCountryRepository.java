package com.apistation.product.internal.infrastructure;

import com.apistation.product.internal.domain.Country;
import com.apistation.product.api.CountryStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

interface JpaCountryRepository extends JpaRepository<Country, Long>, JpaSpecificationExecutor<Country> {

    boolean existsByCountryCode(String countryCode);

    Optional<Country> findByIdAndDeletedFalse(Long id);

    Optional<Country> findByIdAndDeletedTrue(Long id);

    List<Country> findAllByStatusAndDeletedFalseOrderBySortNoAscIdAsc(CountryStatus status);
}
