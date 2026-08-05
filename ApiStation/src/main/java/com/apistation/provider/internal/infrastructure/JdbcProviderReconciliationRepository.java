package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderReconciliationRepository;
import com.apistation.provider.internal.domain.ProviderReconciliationSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class JdbcProviderReconciliationRepository implements ProviderReconciliationRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcProviderReconciliationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ProviderReconciliationSource> findPending(String providerCode, int limit) {
        return jdbcTemplate.query(
                """
                select provider.provider_code,
                       number.external_number_id,
                       number.status,
                       coalesce(attempt.provider_cost_snapshot, attempt.provider_cost, 0) as provider_cost,
                       coalesce(attempt.currency_snapshot, 'UNK') as currency,
                       number.updated_at
                  from sms_number number
                  join provider provider on provider.id = number.provider_id
                  left join sms_order_provider_attempt attempt on attempt.id = number.provider_attempt_id
                 where provider.provider_code = ?
                   and number.status in (
                       'RELEASE_REQUESTING', 'RELEASE_OUTCOME_UNKNOWN', 'RELEASE_FAILED')
                 order by number.updated_at asc, number.id asc
                 limit ?
                """,
                (resultSet, rowNumber) -> new ProviderReconciliationSource(
                        resultSet.getString("provider_code"),
                        resultSet.getString("external_number_id"),
                        resultSet.getString("status"),
                        resultSet.getBigDecimal("provider_cost"),
                        resultSet.getString("currency"),
                        false,
                        resultSet.getTimestamp("updated_at").toLocalDateTime()),
                providerCode,
                limit);
    }
}
