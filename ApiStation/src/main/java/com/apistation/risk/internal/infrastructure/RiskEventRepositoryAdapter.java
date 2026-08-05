package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.internal.domain.RiskEvent;
import com.apistation.risk.internal.domain.RiskEventRepository;
import com.apistation.risk.internal.domain.RiskEventSearchCriteria;
import com.apistation.risk.internal.domain.RiskEventSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
class RiskEventRepositoryAdapter implements RiskEventRepository {

    private final JpaRiskEventRepository repository;

    RiskEventRepositoryAdapter(JpaRiskEventRepository repository) {
        this.repository = repository;
    }

    @Override
    public RiskEvent save(RiskEvent event) {
        return repository.saveAndFlush(event);
    }

    @Override
    public Optional<RiskEvent> findByEventNoForUpdate(String eventNo) {
        return repository.findByEventNoForUpdate(eventNo);
    }

    @Override
    public RiskEventSearchResult search(RiskEventSearchCriteria criteria, int page, int size) {
        Specification<RiskEvent> specification = Specification.unrestricted();
        if (criteria.ruleId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("ruleId"), criteria.ruleId()));
        }
        if (criteria.userId() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("userId"), criteria.userId()));
        }
        if (criteria.clientIp() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("clientIp"), criteria.clientIp()));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt")
                .and(Sort.by(Sort.Direction.DESC, "id"));
        Page<RiskEvent> result = repository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new RiskEventSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
