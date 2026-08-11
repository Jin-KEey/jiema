package com.apistation.provider.internal.infrastructure;

import com.apistation.common.api.error.BusinessException;
import com.apistation.message.api.MessageErrorCode;
import com.apistation.message.api.SensitiveTextReader;
import com.apistation.provider.api.CustomerSmsNumberReader;
import com.apistation.provider.api.CustomerSmsNumberView;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.sql.Timestamp;
import java.time.LocalDateTime;

@Repository
@ConditionalOnProperty(
        prefix = "apistation.message.protection",
        name = "enabled",
        havingValue = "true")
class JdbcCustomerSmsNumberReader implements CustomerSmsNumberReader {

    private final JdbcTemplate jdbcTemplate;
    private final SensitiveTextReader sensitiveTextReader;

    JdbcCustomerSmsNumberReader(
            JdbcTemplate jdbcTemplate,
            SensitiveTextReader sensitiveTextReader) {
        this.jdbcTemplate = jdbcTemplate;
        this.sensitiveTextReader = sensitiveTextReader;
    }

    @Override
    public Optional<CustomerSmsNumberView> getOwned(
            Long userId,
            String orderNo,
            LocalDateTime messageReceivedAfter,
            LocalDateTime visibleAt) {
        List<CustomerSmsNumberRow> rows = jdbcTemplate.query(
                """
                select n.phone_number_ciphertext,
                       n.phone_number_key_version,
                       n.phone_number_masked,
                       n.status,
                       n.allocated_at,
                       n.expires_at
                  from sms_number n
                  join sms_order o on o.id = n.order_id
                 where o.user_id = ?
                   and o.order_no = ?
                   and ((o.message_received_at is null
                         and o.expires_at > ?
                         and n.expires_at > ?)
                        or o.message_received_at > ?)
                """,
                (resultSet, rowNumber) -> new CustomerSmsNumberRow(
                        resultSet.getString("phone_number_ciphertext"),
                        resultSet.getString("phone_number_key_version"),
                        resultSet.getString("phone_number_masked"),
                        resultSet.getString("status"),
                        resultSet.getTimestamp("allocated_at").toLocalDateTime(),
                        resultSet.getTimestamp("expires_at").toLocalDateTime()),
                userId,
                orderNo,
                Timestamp.valueOf(visibleAt),
                Timestamp.valueOf(visibleAt),
                Timestamp.valueOf(messageReceivedAfter));
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        CustomerSmsNumberRow row = rows.get(0);
        try {
            return Optional.of(new CustomerSmsNumberView(
                    sensitiveTextReader.decrypt(row.ciphertext(), row.keyVersion()),
                    row.masked(),
                    row.status(),
                    row.allocatedAt(),
                    row.expiresAt()));
        } catch (IllegalStateException exception) {
            throw new BusinessException(MessageErrorCode.PROTECTION_UNAVAILABLE);
        }
    }

    private record CustomerSmsNumberRow(
            String ciphertext,
            String keyVersion,
            String masked,
            String status,
            java.time.LocalDateTime allocatedAt,
            java.time.LocalDateTime expiresAt) {
    }
}
