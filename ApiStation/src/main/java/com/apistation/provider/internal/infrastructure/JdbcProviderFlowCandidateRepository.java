package com.apistation.provider.internal.infrastructure;

import com.apistation.provider.internal.domain.ProviderFlowCandidate;
import com.apistation.provider.internal.domain.ProviderFlowCandidateRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
class JdbcProviderFlowCandidateRepository implements ProviderFlowCandidateRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcProviderFlowCandidateRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ProviderFlowCandidate> findReady(LocalDateTime now, int limit) {
        return jdbcTemplate.query(
                """
                select so.order_no, so.product_sku_id, so.current_provider_id
                  from sms_order so
                 where so.status in ('CREATED', 'ALLOCATING', 'NUMBER_ALLOCATED', 'WAITING_MESSAGE')
                   and so.expires_at > ?
                   and (so.current_provider_id is not null
                        or exists (
                            select 1
                              from provider_product_mapping mapping
                              join provider upstream on upstream.id = mapping.provider_id
                             where mapping.product_sku_id = so.product_sku_id
                               and mapping.status = 'ACTIVE'
                               and upstream.status = 'ACTIVE'))
                 order by so.updated_at asc, so.id asc
                limit ?
                """,
                (resultSet, rowNumber) -> new ProviderFlowCandidate(
                        resultSet.getString("order_no"),
                        resultSet.getLong("product_sku_id"),
                        resultSet.getObject("current_provider_id", Long.class)),
                now,
                limit);
    }
}
