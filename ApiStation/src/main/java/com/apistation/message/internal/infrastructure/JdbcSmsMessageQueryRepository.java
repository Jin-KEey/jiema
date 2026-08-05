package com.apistation.message.internal.infrastructure;

import com.apistation.message.internal.domain.EncryptedSmsMessageItem;
import com.apistation.message.internal.domain.EncryptedSmsMessagePage;
import com.apistation.message.internal.domain.SmsMessageQueryRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
class JdbcSmsMessageQueryRepository implements SmsMessageQueryRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcSmsMessageQueryRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean ownedOrderExists(Long userId, String orderNo) {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from sms_order where user_id = ? and order_no = ?",
                Long.class,
                userId,
                orderNo);
        return count != null && count > 0;
    }

    @Override
    public EncryptedSmsMessagePage findOwned(
            Long userId,
            String orderNo,
            long offset,
            int limit) {
        Long total = jdbcTemplate.queryForObject(
                """
                select count(*)
                  from sms_message message
                  join sms_order orders on orders.id = message.order_id
                 where orders.user_id = ? and orders.order_no = ?
                """,
                Long.class,
                userId,
                orderNo);
        List<EncryptedSmsMessageItem> items = jdbcTemplate.query(
                """
                select message.content_ciphertext,
                       message.content_key_version,
                       message.verification_code_ciphertext,
                       message.verification_code_key_version,
                       message.received_at
                  from sms_message message
                  join sms_order orders on orders.id = message.order_id
                 where orders.user_id = ? and orders.order_no = ?
                 order by message.received_at asc, message.id asc
                 limit ? offset ?
                """,
                (resultSet, rowNumber) -> new EncryptedSmsMessageItem(
                        resultSet.getString("content_ciphertext"),
                        resultSet.getString("content_key_version"),
                        resultSet.getString("verification_code_ciphertext"),
                        resultSet.getString("verification_code_key_version"),
                        resultSet.getTimestamp("received_at").toLocalDateTime()),
                userId,
                orderNo,
                limit,
                offset);
        return new EncryptedSmsMessagePage(items, total == null ? 0 : total);
    }
}
