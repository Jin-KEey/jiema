package com.apistation.risk.internal.domain;

import java.util.Optional;

public interface RiskEventRepository {

    RiskEvent save(RiskEvent event);

    Optional<RiskEvent> findByEventNoForUpdate(String eventNo);

    RiskEventSearchResult search(RiskEventSearchCriteria criteria, int page, int size);
}
