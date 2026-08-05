package com.apistation.risk.internal.application;

import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.internal.domain.RiskEventRepository;
import com.apistation.risk.internal.domain.RiskEventSearchCriteria;
import com.apistation.risk.internal.domain.RiskEventSearchResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RiskEventQueryService {

    private final RiskEventRepository eventRepository;

    public RiskEventQueryService(RiskEventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    @Transactional(readOnly = true)
    public RiskEventPage search(RiskEventQuery query) {
        if (query.page() < 0 || query.size() < 1 || query.size() > 100
                || (query.ruleId() != null && query.ruleId() <= 0)
                || (query.userId() != null && query.userId() <= 0)) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_QUERY);
        }
        String clientIp = normalizeOptional(query.clientIp());
        RiskEventSearchResult result = eventRepository.search(new RiskEventSearchCriteria(
                query.ruleId(), query.userId(), clientIp, query.status()), query.page(), query.size());
        return new RiskEventPage(
                result.items().stream().map(RiskEventItem::from).toList(),
                query.page(), query.size(), result.totalElements(), result.totalPages());
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.length() > 64 || !normalized.matches("[0-9A-Fa-f:.]+")) {
            throw new BusinessException(RiskErrorCode.INVALID_RULE_QUERY);
        }
        return normalized;
    }
}
