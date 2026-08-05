package com.apistation.risk.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.internal.domain.RiskBlacklistCondition;
import com.apistation.risk.internal.domain.RiskBlacklistConditionCodec;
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
public class RiskBlacklistQueryService {

    private static final int MAXIMUM_PAGE_SIZE = 100;

    private final RiskRuleRepository ruleRepository;
    private final RiskBlacklistConditionCodec conditionCodec;
    private final PathPatternParser pathPatternParser = new PathPatternParser();

    public RiskBlacklistQueryService(
            RiskRuleRepository ruleRepository,
            RiskBlacklistConditionCodec conditionCodec) {
        this.ruleRepository = ruleRepository;
        this.conditionCodec = conditionCodec;
    }

    @Transactional(readOnly = true)
    public RiskBlacklistRuleItem get(Long ruleId) {
        return RiskBlacklistRuleItem.from(find(ruleId), conditionCodec);
    }

    @Transactional(readOnly = true)
    public RiskBlacklistRulePage search(RiskRuleQuery query) {
        validatePage(query.page(), query.size());
        String keyword = normalizeOptional(query.keyword(), 128);
        RiskRuleSearchResult result = ruleRepository.searchBlacklist(
                new RiskRuleSearchCriteria(keyword, query.scope(), query.status()),
                query.page(), query.size());
        return new RiskBlacklistRulePage(
                result.items().stream()
                        .map(rule -> RiskBlacklistRuleItem.from(rule, conditionCodec))
                        .toList(),
                query.page(), query.size(), result.totalElements(), result.totalPages());
    }

    @Transactional(readOnly = true)
    public List<RiskBlacklistRuleSnapshot> activeBlacklists() {
        return ruleRepository.findActiveBlacklistRules().stream()
                .map(this::snapshot)
                .toList();
    }

    void validatePathPattern(String value) {
        try {
            pathPatternParser.parse(value);
        } catch (RuntimeException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
    }

    private RiskBlacklistRuleSnapshot snapshot(RiskRule rule) {
        RiskBlacklistCondition condition = conditionCodec.decode(rule.conditionJson());
        PathPattern compiled = pathPatternParser.parse(condition.pathPattern());
        return new RiskBlacklistRuleSnapshot(
                rule.id(), rule.ruleCode(), rule.scope(), condition, compiled, condition.riskLevel());
    }

    private RiskRule find(Long ruleId) {
        if (ruleId == null || ruleId <= 0) {
            throw new BusinessException(RiskErrorCode.RULE_NOT_FOUND);
        }
        return ruleRepository.findById(ruleId)
                .filter(rule -> RiskRule.BLACKLIST_TYPE.equals(rule.ruleType())
                        && RiskRule.REJECT_ACTION.equals(rule.action()))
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
