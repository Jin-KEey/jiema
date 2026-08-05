package com.apistation.risk.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskRuleScope;
import com.apistation.risk.api.RiskRuleStatus;
import com.apistation.risk.internal.domain.RiskBlacklistCondition;
import com.apistation.risk.internal.domain.RiskBlacklistConditionCodec;
import com.apistation.risk.internal.domain.RiskRule;
import com.apistation.risk.internal.domain.RiskRuleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Service
public class RiskBlacklistManagementService {

    public static final String RULE_CREATE = "RISK_BLACKLIST_RULE_CREATE";
    public static final String RULE_UPDATE = "RISK_BLACKLIST_RULE_UPDATE";
    public static final String RULE_STATUS_CHANGE = "RISK_BLACKLIST_RULE_STATUS_CHANGE";

    private static final String MODULE = "RISK";
    private static final String OPERATOR_TYPE = "ADMIN";
    private static final String TARGET_TYPE = "RISK_RULE";

    private final RiskRuleRepository ruleRepository;
    private final RiskBlacklistConditionCodec conditionCodec;
    private final RiskBlacklistQueryService queryService;
    private final OperationAuditWriter operationAuditWriter;

    public RiskBlacklistManagementService(
            RiskRuleRepository ruleRepository,
            RiskBlacklistConditionCodec conditionCodec,
            RiskBlacklistQueryService queryService,
            OperationAuditWriter operationAuditWriter) {
        this.ruleRepository = ruleRepository;
        this.conditionCodec = conditionCodec;
        this.queryService = queryService;
        this.operationAuditWriter = operationAuditWriter;
    }

    @Transactional
    public RiskBlacklistRuleItem create(CreateRiskBlacklistRuleCommand command) {
        requireOperator(command.operatorId());
        String code = normalizeCode(command.ruleCode());
        if (ruleRepository.existsByRuleCode(code)) {
            auditFailure(RULE_CREATE, code, command.operatorId(), command.clientIp(), command.traceId(),
                    Map.of("ruleCode", code), RiskErrorCode.RULE_CODE_ALREADY_EXISTS);
            throw new BusinessException(RiskErrorCode.RULE_CODE_ALREADY_EXISTS);
        }
        RiskBlacklistCondition condition = condition(
                command.scope(), command.subjectValue(), null, null,
                command.httpMethod(), command.pathPattern(), command.riskLevel());
        RiskRule rule;
        try {
            rule = ruleRepository.save(RiskRule.createBlacklist(
                    code, command.ruleName(), command.scope(), command.priority(),
                    conditionCodec.encode(condition), command.status(), LocalDateTime.now()));
        } catch (DataIntegrityViolationException exception) {
            auditFailure(RULE_CREATE, code, command.operatorId(), command.clientIp(), command.traceId(),
                    Map.of("ruleCode", code), RiskErrorCode.RULE_CODE_ALREADY_EXISTS);
            throw new BusinessException(RiskErrorCode.RULE_CODE_ALREADY_EXISTS);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
        recordSuccess(RULE_CREATE, rule, condition, command.operatorId(), command.clientIp(),
                command.traceId(), null, null);
        return RiskBlacklistRuleItem.from(rule, conditionCodec);
    }

    @Transactional
    public RiskBlacklistRuleItem update(UpdateRiskBlacklistRuleCommand command) {
        requireOperator(command.operatorId());
        RiskRule rule = find(command.ruleId(), RULE_UPDATE, command.operatorId(),
                command.clientIp(), command.traceId());
        verifyVersion(rule, command.version(), RULE_UPDATE, command.operatorId(),
                command.clientIp(), command.traceId());
        RiskBlacklistCondition previousCondition = conditionCodec.decode(rule.conditionJson());
        RiskBlacklistCondition condition = condition(
                command.scope(), command.subjectValue(), rule.scope(), previousCondition,
                command.httpMethod(), command.pathPattern(), command.riskLevel());
        try {
            rule.update(command.ruleName(), command.scope(), command.priority(),
                    conditionCodec.encode(condition), LocalDateTime.now());
            ruleRepository.save(rule);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw conflict(rule, RULE_UPDATE, command.operatorId(), command.clientIp(), command.traceId());
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
        recordSuccess(RULE_UPDATE, rule, condition, command.operatorId(), command.clientIp(),
                command.traceId(), command.reason(), null);
        return RiskBlacklistRuleItem.from(rule, conditionCodec);
    }

    @Transactional
    public RiskBlacklistRuleItem changeStatus(ChangeRiskRuleStatusCommand command) {
        requireOperator(command.operatorId());
        RiskRule rule = find(command.ruleId(), RULE_STATUS_CHANGE, command.operatorId(),
                command.clientIp(), command.traceId());
        verifyVersion(rule, command.version(), RULE_STATUS_CHANGE, command.operatorId(),
                command.clientIp(), command.traceId());
        RiskRuleStatus previous = rule.status();
        if (previous == command.targetStatus()) {
            auditFailure(RULE_STATUS_CHANGE, rule.id().toString(), command.operatorId(),
                    command.clientIp(), command.traceId(), Map.of(
                            "ruleCode", rule.ruleCode(),
                            "previousStatus", previous.name(),
                            "requestedStatus", command.targetStatus().name(),
                            "reason", command.reason()), RiskErrorCode.INVALID_RULE_TRANSITION);
            throw new BusinessException(RiskErrorCode.INVALID_RULE_TRANSITION);
        }
        try {
            rule.changeStatus(command.targetStatus(), LocalDateTime.now());
            ruleRepository.save(rule);
        } catch (ObjectOptimisticLockingFailureException exception) {
            throw conflict(rule, RULE_STATUS_CHANGE, command.operatorId(),
                    command.clientIp(), command.traceId());
        }
        RiskBlacklistCondition condition = conditionCodec.decode(rule.conditionJson());
        recordSuccess(RULE_STATUS_CHANGE, rule, condition, command.operatorId(),
                command.clientIp(), command.traceId(), command.reason(), previous);
        return RiskBlacklistRuleItem.from(rule, conditionCodec);
    }

    private RiskBlacklistCondition condition(
            RiskRuleScope scope,
            String subjectValue,
            RiskRuleScope previousScope,
            RiskBlacklistCondition previousCondition,
            String method,
            String pathPattern,
            com.apistation.risk.api.RiskLevel riskLevel) {
        try {
            String subjectHash;
            if ((subjectValue == null || subjectValue.isBlank())
                    && previousCondition != null && scope == previousScope) {
                subjectHash = previousCondition.subjectHash();
            } else {
                String normalized = RiskSubjectHasher.normalizeBlacklistTarget(scope, subjectValue);
                subjectHash = normalized == null ? null : RiskSubjectHasher.hashSubject(scope, normalized);
            }
            if (scope == RiskRuleScope.GLOBAL && subjectHash != null) {
                throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
            }
            if (scope != RiskRuleScope.GLOBAL && subjectHash == null) {
                throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
            }
            RiskBlacklistCondition condition = new RiskBlacklistCondition(
                    method, pathPattern, subjectHash, riskLevel);
            queryService.validatePathPattern(condition.pathPattern());
            return condition;
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
    }

    private RiskRule find(
            Long ruleId,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        RiskRule rule = ruleId == null ? null : ruleRepository.findById(ruleId).orElse(null);
        if (rule == null || !RiskRule.BLACKLIST_TYPE.equals(rule.ruleType())
                || !RiskRule.REJECT_ACTION.equals(rule.action())) {
            auditFailure(operation, String.valueOf(ruleId), operatorId, clientIp, traceId,
                    Map.of(), RiskErrorCode.RULE_NOT_FOUND);
            throw new BusinessException(RiskErrorCode.RULE_NOT_FOUND);
        }
        return rule;
    }

    private void verifyVersion(
            RiskRule rule,
            long version,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        if (rule.version() != version) {
            throw conflict(rule, operation, operatorId, clientIp, traceId);
        }
    }

    private BusinessException conflict(
            RiskRule rule,
            String operation,
            Long operatorId,
            String clientIp,
            String traceId) {
        auditFailure(operation, rule.id().toString(), operatorId, clientIp, traceId,
                Map.of("ruleCode", rule.ruleCode()), RiskErrorCode.RULE_STATE_CONFLICT);
        return new BusinessException(RiskErrorCode.RULE_STATE_CONFLICT);
    }

    private void recordSuccess(
            String operation,
            RiskRule rule,
            RiskBlacklistCondition condition,
            Long operatorId,
            String clientIp,
            String traceId,
            String reason,
            RiskRuleStatus previousStatus) {
        Map<String, String> details = details(rule, condition);
        if (reason != null) {
            details.put("reason", reason);
        }
        if (previousStatus != null) {
            details.put("previousStatus", previousStatus.name());
            details.put("currentStatus", rule.status().name());
        }
        operationAuditWriter.recordSuccess(auditCommand(
                operation, rule.id().toString(), operatorId, clientIp, traceId, details));
    }

    private void auditFailure(
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details,
            RiskErrorCode errorCode) {
        Map<String, String> controlled = new LinkedHashMap<>(details);
        controlled.put("errorCode", errorCode.code());
        operationAuditWriter.recordFailureSafely(auditCommand(
                operation, targetId, operatorId, clientIp, traceId, controlled));
    }

    private static Map<String, String> details(RiskRule rule, RiskBlacklistCondition condition) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("ruleCode", rule.ruleCode());
        details.put("scope", rule.scope().name());
        if (condition.subjectHash() != null) {
            details.put("subjectHash", condition.subjectHash());
        }
        details.put("httpMethod", condition.httpMethod());
        details.put("pathPattern", condition.pathPattern());
        details.put("priority", Integer.toString(rule.priority()));
        details.put("riskLevel", condition.riskLevel().name());
        details.put("currentStatus", rule.status().name());
        return details;
    }

    private static OperationAuditCommand auditCommand(
            String operation,
            String targetId,
            Long operatorId,
            String clientIp,
            String traceId,
            Map<String, String> details) {
        return new OperationAuditCommand(
                operatorId, OPERATOR_TYPE, MODULE, operation, TARGET_TYPE,
                targetId, details, clientIp, traceId);
    }

    private static void requireOperator(Long operatorId) {
        if (operatorId == null || operatorId <= 0) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
    }

    private static String normalizeCode(String value) {
        if (value == null) {
            throw new BusinessException(RiskErrorCode.INVALID_BLACKLIST_REQUEST);
        }
        return value.strip().toUpperCase(Locale.ROOT);
    }
}
