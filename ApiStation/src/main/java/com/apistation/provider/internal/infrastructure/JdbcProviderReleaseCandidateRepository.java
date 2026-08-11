package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderReleaseCandidate;
import com.apistation.provider.internal.domain.ProviderReleaseCandidateRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class JdbcProviderReleaseCandidateRepository implements ProviderReleaseCandidateRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcProviderReleaseCandidateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ProviderReleaseCandidate> findReady(String providerCode, int limit) {
        return jdbcTemplate.query(
                """
                select number.id as number_id,
                       order_record.order_no,
                       number.external_number_id,
                       provider.provider_code,
                       order_record.product_type_snapshot
                  from sms_number number
                  join sms_order order_record on order_record.id = number.order_id
                  join provider provider on provider.id = number.provider_id
                 where provider.provider_code = ?
                   and number.status = 'ACTIVE'
                   and (order_record.status in ('CANCELLED', 'EXPIRED', 'FAILED')
                        or (order_record.status = 'COMPLETED'
                            and order_record.product_type_snapshot = 'GENERAL_SMS'))
                 order by number.updated_at asc, number.id asc
                 limit ?
                """,
                (resultSet, rowNumber) -> new ProviderReleaseCandidate(
                        resultSet.getLong("number_id"),
                        resultSet.getString("order_no"),
                        resultSet.getString("external_number_id"),
                        resultSet.getString("provider_code"),
                        com.apistation.provider.api.SmsProductMode.valueOf(
                                resultSet.getString("product_type_snapshot"))),
                providerCode,
                limit);
    }
}
