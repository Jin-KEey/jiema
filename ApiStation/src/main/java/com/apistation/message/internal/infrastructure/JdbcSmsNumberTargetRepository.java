package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.SmsNumberStatus;
import com.apistation.message.internal.domain.SmsNumberTarget;
import com.apistation.message.internal.domain.SmsNumberTargetRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
class JdbcSmsNumberTargetRepository implements SmsNumberTargetRepository {

    private static final String SELECT_COLUMNS = """
            select n.id, n.order_id, o.user_id, n.provider_id, p.provider_code,
                   n.external_number_id, o.order_no, n.status
              from sms_number n
              join sms_order o on o.id = n.order_id
              join provider p on p.id = n.provider_id
            """;

    private final JdbcTemplate jdbcTemplate;

    JdbcSmsNumberTargetRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<SmsNumberTarget> findByProviderCodeAndExternalAllocationId(
            String providerCode,
            String externalAllocationId) {
        return query(
                SELECT_COLUMNS + " where p.provider_code = ? and n.external_number_id = ?",
                providerCode,
                externalAllocationId);
    }

    @Override
    public Optional<SmsNumberTarget> findByIdForUpdate(Long numberId) {
        return query(SELECT_COLUMNS + " where n.id = ? for update", numberId);
    }

    private Optional<SmsNumberTarget> query(String sql, Object... parameters) {
        List<SmsNumberTarget> targets = jdbcTemplate.query(sql, this::map, parameters);
        return targets.stream().findFirst();
    }

    private SmsNumberTarget map(
            java.sql.ResultSet resultSet,
            int rowNumber) throws java.sql.SQLException {
        return new SmsNumberTarget(
                resultSet.getLong("id"),
                resultSet.getLong("order_id"),
                resultSet.getLong("user_id"),
                resultSet.getLong("provider_id"),
                resultSet.getString("provider_code"),
                resultSet.getString("external_number_id"),
                resultSet.getString("order_no"),
                SmsNumberStatus.valueOf(resultSet.getString("status")));
    }
}
