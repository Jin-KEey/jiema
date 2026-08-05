package com.apistation.auth.internal.infrastructure;

import com.apistation.auth.internal.domain.OperationAudit;
import com.apistation.auth.internal.domain.OperationAuditRepository;
import com.apistation.auth.internal.domain.OperationAuditSearchCriteria;
import com.apistation.auth.internal.domain.OperationAuditSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

@Repository
class OperationAuditRepositoryAdapter implements OperationAuditRepository {

    private final JpaOperationAuditRepository jpaOperationAuditRepository;

    OperationAuditRepositoryAdapter(JpaOperationAuditRepository jpaOperationAuditRepository) {
        this.jpaOperationAuditRepository = jpaOperationAuditRepository;
    }

    @Override
    public void save(OperationAudit operationAudit) {
        jpaOperationAuditRepository.saveAndFlush(operationAudit);
    }

    @Override
    public OperationAuditSearchResult search(
            OperationAuditSearchCriteria criteria,
            int page,
            int size) {
        Specification<OperationAudit> specification = (root, query, criteriaBuilder) ->
                criteriaBuilder.conjunction();
        if (criteria.operatorId() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("operatorId"), criteria.operatorId()));
        }
        if (criteria.operation() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("operation"), criteria.operation()));
        }
        if (criteria.result() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("result"), criteria.result()));
        }
        if (criteria.targetType() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("targetType"), criteria.targetType()));
        }
        if (criteria.targetId() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.equal(root.get("targetId"), criteria.targetId()));
        }
        if (criteria.from() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.greaterThanOrEqualTo(root.get("createdAt"), criteria.from()));
        }
        if (criteria.to() != null) {
            specification = specification.and((root, query, criteriaBuilder) ->
                    criteriaBuilder.lessThanOrEqualTo(root.get("createdAt"), criteria.to()));
        }

        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<OperationAudit> result = jpaOperationAuditRepository.findAll(
                specification,
                PageRequest.of(page, size, sort));
        return new OperationAuditSearchResult(
                result.getContent(),
                result.getTotalElements(),
                result.getTotalPages());
    }
}
