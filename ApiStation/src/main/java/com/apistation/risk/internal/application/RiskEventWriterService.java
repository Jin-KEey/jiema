package com.apistation.risk.internal.application;

import com.apistation.risk.api.RiskRequestContext;
import com.apistation.risk.internal.domain.RiskEvent;
import com.apistation.risk.internal.domain.RiskEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class RiskEventWriterService {

    private final RiskEventRepository eventRepository;
    private final ObjectMapper objectMapper;

    public RiskEventWriterService(
            RiskEventRepository eventRepository,
            ObjectMapper objectMapper) {
        this.eventRepository = eventRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String recordRateLimitExceeded(
            RiskRateLimitRuleSnapshot rule,
            RiskRequestContext context,
            String subjectHash,
            RiskCounterDecision decision) {
        String eventNo = "RE" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        RiskEvent event = RiskEvent.rateLimitExceeded(
                eventNo,
                rule.ruleId(),
                context.userId(),
                context.apiClientId(),
                rule.condition().riskLevel(),
                rule.scope().name(),
                subjectHash,
                encodeDetails(rule, context, decision),
                context.clientIp(),
                LocalDateTime.now());
        return eventRepository.save(event).eventNo();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String recordBlacklistMatched(
            RiskBlacklistRuleSnapshot rule,
            RiskRequestContext context,
            String subjectHash) {
        String eventNo = eventNo();
        RiskEvent event = RiskEvent.blacklistMatched(
                eventNo,
                rule.ruleId(),
                context.userId(),
                context.apiClientId(),
                rule.riskLevel(),
                rule.scope().name(),
                subjectHash,
                encodeBlacklistDetails(rule, context),
                context.clientIp(),
                LocalDateTime.now());
        return eventRepository.save(event).eventNo();
    }

    private String encodeDetails(
            RiskRateLimitRuleSnapshot rule,
            RiskRequestContext context,
            RiskCounterDecision decision) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ruleCode", rule.ruleCode());
        details.put("httpMethod", rule.condition().httpMethod());
        details.put("pathPattern", rule.condition().pathPattern());
        details.put("limit", decision.limit());
        details.put("windowSeconds", rule.condition().windowSeconds());
        details.put("observed", decision.observed());
        details.put("retryAfterSeconds", decision.retryAfterSeconds());
        if (context.requestId() != null) {
            details.put("requestId", context.requestId());
        }
        try {
            return objectMapper.writeValueAsString(details);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to encode controlled risk event details", exception);
        }
    }

    private String encodeBlacklistDetails(
            RiskBlacklistRuleSnapshot rule,
            RiskRequestContext context) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("ruleCode", rule.ruleCode());
        details.put("scope", rule.scope().name());
        details.put("httpMethod", rule.condition().httpMethod());
        details.put("pathPattern", rule.condition().pathPattern());
        if (context.requestId() != null) {
            details.put("requestId", context.requestId());
        }
        try {
            return objectMapper.writeValueAsString(details);
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Unable to encode controlled blacklist event details", exception);
        }
    }

    private static String eventNo() {
        return "RE" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
    }
}
