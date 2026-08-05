package com.apistation.risk.internal.infrastructure;

import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.domain.RiskRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;

interface JpaRiskRuleRepository extends JpaRepository<RiskRule, Long>, JpaSpecificationExecutor<RiskRule> {

    boolean existsByRuleCode(String ruleCode);

    List<RiskRule> findAllByRuleTypeAndActionAndStatusOrderByPriorityAscIdAsc(
            String ruleType,
            String action,
            RiskRuleStatus status);
}
