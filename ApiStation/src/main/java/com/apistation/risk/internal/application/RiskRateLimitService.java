package com.apistation.risk.internal.application;

import com.apistation.common.api.observability.OperationalMetrics;
import com.apistation.risk.api.RiskControlUnavailableException;
import com.apistation.risk.api.RiskGuardDecision;
import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.api.RiskRequestGuard;
import com.apistation.risk.api.RiskRuleScope;
import org.springframework.http.server.PathContainer;

import java.util.List;

public final class RiskRateLimitService implements RiskRequestGuard {

    private final RiskBlacklistQueryService blacklistQueryService;
    private final RiskRuleQueryService ruleQueryService;
    private final RiskCounter riskCounter;
    private final RiskEventWriterService eventWriterService;
    private final OperationalMetrics operationalMetrics;

    public RiskRateLimitService(
            RiskRuleQueryService ruleQueryService,
            RiskCounter riskCounter,
            RiskEventWriterService eventWriterService) {
        this(null, ruleQueryService, riskCounter, eventWriterService, OperationalMetrics.noop());
    }

    public RiskRateLimitService(
            RiskBlacklistQueryService blacklistQueryService,
            RiskRuleQueryService ruleQueryService,
            RiskCounter riskCounter,
            RiskEventWriterService eventWriterService) {
        this(blacklistQueryService, ruleQueryService, riskCounter,
                eventWriterService, OperationalMetrics.noop());
    }

    public RiskRateLimitService(
            RiskBlacklistQueryService blacklistQueryService,
            RiskRuleQueryService ruleQueryService,
            RiskCounter riskCounter,
            RiskEventWriterService eventWriterService,
            OperationalMetrics operationalMetrics) {
        this.blacklistQueryService = blacklistQueryService;
        this.ruleQueryService = ruleQueryService;
        this.riskCounter = riskCounter;
        this.eventWriterService = eventWriterService;
        this.operationalMetrics = operationalMetrics;
    }

    @Override
    public RiskGuardDecision evaluate(RiskRequestContext context) {
        try {
            PathContainer requestPath = PathContainer.parsePath(context.requestPath());
            if (blacklistQueryService != null) {
                RiskGuardDecision blacklistDecision = evaluateBlacklists(context, requestPath);
                if (!blacklistDecision.allowed()) {
                    return blacklistDecision;
                }
            }
            List<RiskRateLimitRuleSnapshot> rules = ruleQueryService.activeRateLimits();
            for (RiskRateLimitRuleSnapshot rule : rules) {
                if (!matches(rule, context, requestPath)) {
                    continue;
                }
                String subject = subject(rule.scope(), context);
                if (subject == null) {
                    continue;
                }
                String subjectHash = hash(rule.scope().name() + ":" + subject);
                RiskCounterDecision decision = riskCounter.acquire(
                        rule.ruleId(), subjectHash, rule.condition().limit(),
                        rule.condition().windowSeconds());
                if (!decision.allowed()) {
                    String eventNo = eventWriterService.recordRateLimitExceeded(
                            rule, context, subjectHash, decision);
                    operationalMetrics.recordRiskRejection("RATE_LIMIT");
                    return RiskGuardDecision.reject(decision.retryAfterSeconds(), eventNo);
                }
            }
            return RiskGuardDecision.allow();
        } catch (RiskControlUnavailableException exception) {
            operationalMetrics.recordRiskUnavailable();
            throw exception;
        } catch (RuntimeException exception) {
            operationalMetrics.recordRiskUnavailable();
            throw new RiskControlUnavailableException(exception);
        }
    }

    private RiskGuardDecision evaluateBlacklists(
            RiskRequestContext context,
            PathContainer requestPath) {
        for (RiskBlacklistRuleSnapshot rule : blacklistQueryService.activeBlacklists()) {
            if (!matches(rule, context, requestPath)) {
                continue;
            }
            String subject = blacklistSubject(rule.scope(), context);
            if (subject == null) {
                continue;
            }
            String subjectHash = RiskSubjectHasher.hashSubject(rule.scope(), subject);
            if (rule.condition().subjectHash() != null
                    && !rule.condition().subjectHash().equals(subjectHash)) {
                continue;
            }
            String eventNo = eventWriterService.recordBlacklistMatched(
                    rule, context, subjectHash);
            operationalMetrics.recordRiskRejection("BLACKLIST");
            return RiskGuardDecision.rejectBlacklist(eventNo);
        }
        return RiskGuardDecision.allow();
    }

    private static boolean matches(
            RiskRateLimitRuleSnapshot rule,
            RiskRequestContext context,
            PathContainer requestPath) {
        String configuredMethod = rule.condition().httpMethod();
        return ("*".equals(configuredMethod) || configuredMethod.equals(context.httpMethod()))
                && rule.compiledPath().matches(requestPath);
    }

    private static boolean matches(
            RiskBlacklistRuleSnapshot rule,
            RiskRequestContext context,
            PathContainer requestPath) {
        String configuredMethod = rule.condition().httpMethod();
        return ("*".equals(configuredMethod) || configuredMethod.equals(context.httpMethod()))
                && rule.compiledPath().matches(requestPath);
    }

    private static String blacklistSubject(RiskRuleScope scope, RiskRequestContext context) {
        String value = switch (scope) {
            case GLOBAL -> "GLOBAL";
            case USER -> context.userId() == null ? null : context.userId().toString();
            case IP -> context.clientIp();
            case API_CLIENT -> context.apiClientId() == null ? null : context.apiClientId().toString();
            case PRODUCT -> null;
        };
        return RiskSubjectHasher.normalizeRuntimeSubject(scope, value);
    }

    private static String subject(RiskRuleScope scope, RiskRequestContext context) {
        return switch (scope) {
            case GLOBAL -> "GLOBAL";
            case USER -> context.userId() == null ? null : context.userId().toString();
            case IP -> context.clientIp();
            case API_CLIENT -> context.apiClientId() == null ? null : context.apiClientId().toString();
            case PRODUCT -> throw new IllegalStateException("PRODUCT risk scope is unsupported");
        };
    }

    static String hash(String value) {
        return RiskSubjectHasher.hash(value);
    }
}
