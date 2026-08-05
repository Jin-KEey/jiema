package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.domain.RiskRule;
import com.apistation.risk.internal.domain.RiskRuleRepository;
import com.apistation.risk.internal.domain.RiskRuleSearchCriteria;
import com.apistation.risk.internal.domain.RiskRuleSearchResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Repository
class RiskRuleRepositoryAdapter implements RiskRuleRepository {

    private final JpaRiskRuleRepository repository;

    RiskRuleRepositoryAdapter(JpaRiskRuleRepository repository) {
        this.repository = repository;
    }

    @Override
    public boolean existsByRuleCode(String ruleCode) {
        return repository.existsByRuleCode(ruleCode);
    }

    @Override
    public Optional<RiskRule> findById(Long ruleId) {
        return repository.findById(ruleId);
    }

    @Override
    public RiskRule save(RiskRule rule) {
        return repository.saveAndFlush(rule);
    }

    @Override
    public List<RiskRule> findActiveRateLimitRules() {
        return repository.findAllByRuleTypeAndActionAndStatusOrderByPriorityAscIdAsc(
                RiskRule.RATE_LIMIT_TYPE, RiskRule.LIMIT_ACTION, RiskRuleStatus.ACTIVE);
    }

    @Override
    public List<RiskRule> findActiveBlacklistRules() {
        return repository.findAllByRuleTypeAndActionAndStatusOrderByPriorityAscIdAsc(
                RiskRule.BLACKLIST_TYPE, RiskRule.REJECT_ACTION, RiskRuleStatus.ACTIVE);
    }

    @Override
    public RiskRuleSearchResult search(RiskRuleSearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, RiskRule.RATE_LIMIT_TYPE, RiskRule.LIMIT_ACTION);
    }

    @Override
    public RiskRuleSearchResult searchBlacklist(RiskRuleSearchCriteria criteria, int page, int size) {
        return search(criteria, page, size, RiskRule.BLACKLIST_TYPE, RiskRule.REJECT_ACTION);
    }

    private RiskRuleSearchResult search(
            RiskRuleSearchCriteria criteria,
            int page,
            int size,
            String ruleType,
            String action) {
        Specification<RiskRule> specification = (root, query, builder) -> builder.and(
                builder.equal(root.get("ruleType"), ruleType),
                builder.equal(root.get("action"), action));
        if (criteria.scope() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("scope"), criteria.scope()));
        }
        if (criteria.status() != null) {
            specification = specification.and((root, query, builder) ->
                    builder.equal(root.get("status"), criteria.status()));
        }
        if (criteria.keyword() != null) {
            String pattern = "%" + criteria.keyword().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, builder) -> builder.or(
                    builder.like(builder.lower(root.get("ruleCode")), pattern),
                    builder.like(builder.lower(root.get("ruleName")), pattern)));
        }
        Sort sort = Sort.by(Sort.Direction.ASC, "priority")
                .and(Sort.by(Sort.Direction.ASC, "id"));
        Page<RiskRule> result = repository.findAll(
                specification, PageRequest.of(page, size, sort));
        return new RiskRuleSearchResult(
                result.getContent(), result.getTotalElements(), result.getTotalPages());
    }
}
