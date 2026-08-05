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
                select order_no
                  from sms_order
                 where status in ('CREATED', 'ALLOCATING', 'NUMBER_ALLOCATED', 'WAITING_MESSAGE')
                   and expires_at > ?
                 order by updated_at asc, id asc
                 limit ?
                """,
                (resultSet, rowNumber) -> new ProviderFlowCandidate(resultSet.getString("order_no")),
                now,
                limit);
    }
}
