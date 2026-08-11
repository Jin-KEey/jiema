package com.apistation.product.internal.infrastructure;

import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.domain.ServiceProject;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

interface JpaServiceProjectRepository
        extends JpaRepository<ServiceProject, Long>, JpaSpecificationExecutor<ServiceProject> {

    boolean existsByServiceCode(String serviceCode);

    Optional<ServiceProject> findByIdAndDeletedFalse(Long id);

    Optional<ServiceProject> findByIdAndDeletedTrue(Long id);

    List<ServiceProject> findAllByStatusAndDeletedFalseOrderBySortNoAscIdAsc(ServiceStatus status);
}
