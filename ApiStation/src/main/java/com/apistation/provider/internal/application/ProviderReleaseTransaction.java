package com.apistation.provider.internal.application;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

@Service
public class ProviderReleaseTransaction {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbcTemplate;

    public ProviderReleaseTransaction(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claim(long numberId) {
        return jdbcTemplate.update(
                """
                update sms_number
                   set status = 'RELEASE_REQUESTING', updated_at = ?
                 where id = ?
                   and status = 'ACTIVE'
                   and order_id in (
                       select id from sms_order
                        where status in ('CANCELLED', 'EXPIRED', 'FAILED')
                           or (status = 'COMPLETED' and product_type_snapshot = 'GENERAL_SMS')
                   )
                """,
                now(),
                numberId) == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markReleased(long numberId) {
        LocalDateTime now = now();
        requireSingleUpdate(jdbcTemplate.update(
                """
                update sms_number
                   set status = 'RELEASED', released_at = ?, updated_at = ?
                 where id = ? and status = 'RELEASE_REQUESTING'
                """,
                now, now, numberId));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markOutcomeUnknown(long numberId) {
        mark(numberId, "RELEASE_OUTCOME_UNKNOWN");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markFailed(long numberId) {
        mark(numberId, "RELEASE_FAILED");
    }

    private void mark(long numberId, String status) {
        requireSingleUpdate(jdbcTemplate.update(
                """
                update sms_number
                   set status = ?, updated_at = ?
                 where id = ? and status = 'RELEASE_REQUESTING'
                """,
                status, now(), numberId));
    }

    private static void requireSingleUpdate(int updated) {
        if (updated != 1) {
            throw new IllegalStateException("provider release state changed concurrently");
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(BUSINESS_ZONE).truncatedTo(ChronoUnit.MILLIS);
    }
}
