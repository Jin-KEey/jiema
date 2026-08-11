package com.apistation.identity.internal.infrastructure;

import com.apistation.identity.internal.domain.IdentityProductConfig;
import com.apistation.identity.internal.domain.IdentityProductConfigRepository;
import com.apistation.identity.api.IdentityErrorCode;
import com.apistation.common.api.error.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;

@Repository
public class JdbcIdentityProductConfigRepository implements IdentityProductConfigRepository {
    private final JdbcTemplate jdbc;
    public JdbcIdentityProductConfigRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public IdentityProductConfig get() { return jdbc.queryForObject("SELECT * FROM identity_product_config WHERE id=1", this::map); }
    @Override public IdentityProductConfig update(java.math.BigDecimal price, String currency, long expectedVersion) {
        int updated = jdbc.update("UPDATE identity_product_config SET price=?,currency=?,version=version+1 WHERE id=1 AND version=?", price, currency, expectedVersion);
        if (updated != 1) throw new BusinessException(IdentityErrorCode.PRICE_STATE_CONFLICT);
        return get();
    }
    private IdentityProductConfig map(ResultSet rs, int row) throws SQLException {
        Timestamp t = rs.getTimestamp("updated_at");
        return new IdentityProductConfig(rs.getLong("id"), rs.getBigDecimal("price"), rs.getString("currency"), rs.getLong("version"), t == null ? null : t.toLocalDateTime());
    }
}
