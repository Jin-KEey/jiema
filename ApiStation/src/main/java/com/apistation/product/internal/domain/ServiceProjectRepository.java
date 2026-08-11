package com.apistation.product.internal.domain;

import java.util.List;
import java.util.Optional;

public interface ServiceProjectRepository {

    boolean existsByServiceCode(String serviceCode);

    Optional<ServiceProject> findById(Long serviceId);

    Optional<ServiceProject> findByIdIncludingDeleted(Long serviceId);

    ServiceProject save(ServiceProject serviceProject);

    void deletePermanently(ServiceProject serviceProject);

    ServiceProjectSearchResult search(ServiceProjectSearchCriteria criteria, int page, int size);

    ServiceProjectSearchResult searchDeleted(ServiceProjectSearchCriteria criteria, int page, int size);

    List<ServiceProject> findActive();

    boolean hasSkuReferences(Long serviceId);
}
