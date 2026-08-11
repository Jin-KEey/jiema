package com.apistation.identity.internal.infrastructure;

import com.apistation.identity.internal.domain.IdentityPurchase;
import com.apistation.identity.internal.domain.IdentityPurchaseRepository;
import com.apistation.identity.internal.domain.IdentityPurchaseSearchResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcIdentityPurchaseRepository implements IdentityPurchaseRepository {
    private final JdbcTemplate jdbc;
    public JdbcIdentityPurchaseRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public Optional<IdentityPurchase> findByUserIdAndIdempotencyKey(Long userId, String key) {
        List<IdentityPurchase> rows = jdbc.query("SELECT * FROM identity_purchase WHERE user_id=? AND idempotency_key=?", this::map, userId, key);
        return rows.stream().findFirst();
    }

    @Override
    public IdentityPurchase save(IdentityPurchase p) {
        jdbc.update("INSERT INTO identity_purchase(inventory_id,user_id,price,currency,idempotency_key,freeze_transaction_no,debit_transaction_no,purchased_at) VALUES (?,?,?,?,?,?,?,?)",
                p.inventoryId(), p.userId(), p.price(), p.currency(), p.idempotencyKey(), p.freezeTransactionNo(), p.debitTransactionNo(), Timestamp.valueOf(p.purchasedAt()));
        Long id = jdbc.queryForObject("SELECT id FROM identity_purchase WHERE user_id=? AND idempotency_key=?", Long.class, p.userId(), p.idempotencyKey());
        return new IdentityPurchase(id, p.inventoryId(), p.userId(), p.price(), p.currency(), p.idempotencyKey(), p.freezeTransactionNo(), p.debitTransactionNo(), p.purchasedAt());
    }

    @Override
    public IdentityPurchaseSearchResult searchVisibleByUserId(
            Long userId,
            LocalDateTime purchasedAfter,
            int page,
            int size) {
        Timestamp cutoff = Timestamp.valueOf(purchasedAfter);
        Long total = jdbc.queryForObject(
                "SELECT COUNT(*) FROM identity_purchase WHERE user_id=? AND purchased_at>?",
                Long.class,
                userId,
                cutoff);
        int offset = page * size;
        List<IdentityPurchase> rows = jdbc.query(
                "SELECT * FROM identity_purchase WHERE user_id=? AND purchased_at>? ORDER BY id DESC LIMIT ? OFFSET ?",
                this::map,
                userId,
                cutoff,
                size,
                offset);
        long count = total == null ? 0 : total;
        return new IdentityPurchaseSearchResult(rows, count, (count + size - 1) / size);
    }

    private IdentityPurchase map(ResultSet rs, int row) throws SQLException {
        return new IdentityPurchase(rs.getLong("id"), rs.getLong("inventory_id"), rs.getLong("user_id"), rs.getBigDecimal("price"), rs.getString("currency"), rs.getString("idempotency_key"), rs.getString("freeze_transaction_no"), rs.getString("debit_transaction_no"), rs.getTimestamp("purchased_at").toLocalDateTime());
    }
}
