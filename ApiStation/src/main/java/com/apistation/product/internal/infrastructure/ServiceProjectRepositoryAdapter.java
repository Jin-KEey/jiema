package com.apistation.product.internal.infrastructure;

import com.apistation.product.api.ServiceStatus;
import com.apistation.product.internal.domain.ServiceProject;
import com.apistation.product.internal.domain.ServiceProjectRepository;
import com.apistation.product.internal.domain.ServiceProjectSearchCriteria;
import com.apistation.product.internal.domain.ServiceProjectSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
class ServiceProjectRepositoryAdapter implements ServiceProjectRepository {

    private final JpaServiceProjectRepository jpaRepository;
    private final JdbcTemplate jdbcTemplate;

    ServiceProjectRepositoryAdapter(JpaServiceProjectRepository jpaRepository, JdbcTemplate jdbcTemplate) {
        this.jpaRepository = jpaRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean existsByServiceCode(String serviceCode) {
        return jpaRepository.existsByServiceCode(serviceCode);
    }

    @Override
    public Optional<ServiceProject> findById(Long serviceId) {
        return jpaRepository.findByIdAndDeletedFalse(serviceId);
    }

    @Override
    public Optional<ServiceProject> findByIdIncludingDeleted(Long serviceId) {
        return jpaRepository.findByIdAndDeletedTrue(serviceId);
    }

    @Override
    public ServiceProject save(ServiceProject serviceProject) {
        return jpaRepository.saveAndFlush(serviceProject);
    }

    @Override
    public void deletePermanently(ServiceProject serviceProject) {
        jpaRepository.delete(serviceProject);
        jpaRepository.flush();
    }

    @Override
    public ServiceProjectSearchResult search(
            ServiceProjectSearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, false);
    }

    @Override
    public ServiceProjectSearchResult searchDeleted(
            ServiceProjectSearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, true);
    }

    private ServiceProjectSearchResult search(
            ServiceProjectSearchCriteria criteria, int page, int size, boolean deleted) {
        Specification<ServiceProject> specification = (root, query, builder) ->
                deleted ? builder.isTrue(root.get("deleted")) : builder.isFalse(root.get("deleted"));
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.get("serviceCode")), pattern),
                    builder.like(builder.lower(root.get("serviceName")), pattern),
                    builder.like(builder.lower(root.get("platformName")), pattern)));
        }
        Sort sort = Sort.by(Sort.Direction.ASC, "sortNo")
                .and(Sort.by(Sort.Direction.ASC, "id"));
        Page<ServiceProject> result = jpaRepository.findAll(
                specification,
                PageRequest.of(page, size, sort));
        return new ServiceProjectSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }

    @Override
    public List<ServiceProject> findActive() {
        return jpaRepository.findAllByStatusAndDeletedFalseOrderBySortNoAscIdAsc(ServiceStatus.ACTIVE);
    }

    @Override
    public boolean hasSkuReferences(Long serviceId) {
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from product_sku where service_id = ?",
                Integer.class,
                serviceId);
        return count != null && count > 0;
    }
}
