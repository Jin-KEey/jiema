package com.apistation.risk.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.internal.domain.RiskRateLimitCondition;
import com.apistation.risk.internal.domain.RiskRateLimitConditionCodec;
import com.apistation.risk.internal.domain.RiskRule;
import com.apistation.risk.internal.domain.RiskRuleRepository;
import com.apistation.risk.internal.domain.RiskRuleSearchCriteria;
import com.apistation.risk.internal.domain.RiskRuleSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.List;

@Service
public class RiskRuleQueryService {

    private static final int MAXIMUM_PAGE_SIZE = 100;

    private final RiskRuleRepository ruleRepository;
    private final RiskRateLimitConditionCodec conditionCodec;
    private final PathPatternParser pathPatternParser = new PathPatternParser();

    public RiskRuleQueryService(
            RiskRuleRepository ruleRepository,
            RiskRateLimitConditionCodec conditionCodec) {
        this.ruleRepository = ruleRepository;
        this.conditionCodec = conditionCodec;
    }

    @Transactional(readOnly = true)
    public RiskRateLimitRuleItem get(Long ruleId) {
        return RiskRateLimitRuleItem.from(find(ruleId), conditionCodec);
    }

    @Transactional(readOnly = true)
    public RiskRulePage search(RiskRuleQuery query) {
        validatePage(query.page(), query.size());
        String keyword = normalizeOptional(query.keyword(), 128);
        RiskRuleSearchResult result = ruleRepository.search(
                new RiskRuleSearchCriteria(keyword, query.scope(), query.status()),
                query.page(), query.size());
        return new RiskRulePage(
                result.items().stream()
                        .map(rule -> RiskRateLimitRuleItem.from(rule, conditionCodec))
                        .toList(),
                query.page(), query.size(), result.totalElements(), result.totalPages());
    }

    @Transactional(readOnly = true)
    public List<RiskRateLimitRuleSnapshot> activeRateLimits() {
        return ruleRepository.findActiveRateLimitRules().stream()
                .map(this::snapshot)
                .toList();
    }

    void validatePathPattern(String pathPattern) {
        try {
            pathPatternParser.parse(pathPattern);
        } catch (RuntimeException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_REQUEST);
        }
    }

    private RiskRateLimitRuleSnapshot snapshot(RiskRule rule) {
        RiskRateLimitCondition condition = conditionCodec.decode(rule.conditionJson());
        PathPattern compiled = pathPatternParser.parse(condition.pathPattern());
        return new RiskRateLimitRuleSnapshot(
                rule.id(), rule.ruleCode(), rule.scope(), condition, compiled);
    }

    private RiskRule find(Long ruleId) {
        if (ruleId == null || ruleId <= 0) {
            throw new BusinessException(RiskErrorCode.RULE_NOT_FOUND);
        }
        return ruleRepository.findById(ruleId)
                .filter(rule -> RiskRule.RATE_LIMIT_TYPE.equals(rule.ruleType()))
                .orElseThrow(() -> new BusinessException(RiskErrorCode.RULE_NOT_FOUND));
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > MAXIMUM_PAGE_SIZE) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_QUERY);
        }
    }

    private static String normalizeOptional(String value, int maximumLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > maximumLength
                || normalized.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint)
                        || Character.getType(codePoint) == Character.FORMAT)) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_QUERY);
        }
        return normalized;
    }
}
