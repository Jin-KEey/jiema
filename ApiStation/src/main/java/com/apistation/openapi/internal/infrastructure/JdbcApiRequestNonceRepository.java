package com.apistation.openapi.internal.infrastructure;

import com.apistation.openapi.internal.domain.ApiRequestNonceRepository;
import com.apistation.openapi.internal.domain.ApiRequestNonceReservation;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Repository
@ConditionalOnProperty(
        prefix = "apistation.openapi.signature",
        name = "enabled",
        havingValue = "true")
class JdbcApiRequestNonceRepository implements ApiRequestNonceRepository {

    private static final String SCOPE = "OPENAPI_SIGNATURE_NONCE";

    private final JdbcTemplate jdbcTemplate;

    JdbcApiRequestNonceRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public ApiRequestNonceReservation reserve(
            Long apiClientId,
            Long userId,
            String clientId,
            long clientVersion,
            String nonce,
            String requestHash,
            LocalDateTime now,
            LocalDateTime expiresAt) {
        int inserted;
        try {
            inserted = jdbcTemplate.update("""
                    insert into biz_idempotency_record (
                        scope, owner_id, idempotency_key, request_hash,
                        biz_type, biz_id, biz_no, status, response_code,
                        expires_at, created_at, updated_at)
                    select ?, ?, ?, ?,
                           'OPENAPI_REQUEST', api_client.id, api_client.client_id,
                           'SUCCESS', 'OPENAPI_AUTHENTICATED', ?, ?, ?
                    from api_client
                    where api_client.id = ?
                      and api_client.user_id = ?
                      and api_client.client_id = ?
                      and api_client.version = ?
                      and api_client.status = 'ACTIVE'
                      and (api_client.expires_at is null or api_client.expires_at > ?)
                      and api_client.secret_ciphertext is not null
                      and api_client.secret_key_version is not null
                    """,
                    SCOPE, clientId, nonce, requestHash,
                    expiresAt, now, now,
                    apiClientId, userId, clientId, clientVersion, now);
        } catch (DuplicateKeyException exception) {
            return ApiRequestNonceReservation.REPLAY;
        }
        if (inserted != 1) {
            return ApiRequestNonceReservation.CLIENT_UNAVAILABLE;
        }
        return ApiRequestNonceReservation.ACCEPTED;
    }

    @Override
    @Transactional
    public void markClientUsed(
            Long apiClientId,
            Long userId,
            String clientId,
            long clientVersion,
            LocalDateTime now) {
        jdbcTemplate.update("""
                update api_client
                set last_used_at = ?
                where id = ? and user_id = ? and client_id = ? and version = ?
                  and status = 'ACTIVE'
                  and (expires_at is null or expires_at > ?)
                """, now, apiClientId, userId, clientId, clientVersion, now);
    }

    @Override
    @Transactional
    public int cleanupExpired(LocalDateTime now, int batchSize) {
        List<Long> ids = jdbcTemplate.queryForList("""
                select id from biz_idempotency_record
                where scope = ? and expires_at <= ?
                order by expires_at, id
                limit ?
                """, Long.class, SCOPE, now, batchSize);
        if (ids.isEmpty()) {
            return 0;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        List<Object> parameters = new ArrayList<>(ids.size() + 1);
        parameters.add(SCOPE);
        parameters.addAll(ids);
        return jdbcTemplate.update(
                "delete from biz_idempotency_record where scope = ? and id in ("
                        + placeholders + ")",
                parameters.toArray());
    }
}
