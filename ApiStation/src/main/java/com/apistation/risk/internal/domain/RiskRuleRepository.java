package com.apistation.risk.internal.domain;

import java.util.List;
import java.util.Optional;

public interface RiskRuleRepository {

    boolean existsByRuleCode(String ruleCode);

    Optional<RiskRule> findById(Long ruleId);

    RiskRule save(RiskRule rule);

    List<RiskRule> findActiveRateLimitRules();

    List<RiskRule> findActiveBlacklistRules();

    RiskRuleSearchResult search(RiskRuleSearchCriteria criteria, int page, int size);

    RiskRuleSearchResult searchBlacklist(RiskRuleSearchCriteria criteria, int page, int size);
}
