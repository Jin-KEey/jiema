package com.apistation.identity.internal.infrastructure;

import com.apistation.identity.internal.domain.IdentityInventory;
import com.apistation.identity.internal.domain.IdentityInventoryRepository;
import com.apistation.identity.internal.domain.IdentityInventorySearchCriteria;
import com.apistation.identity.internal.domain.IdentityInventorySearchResult;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class JdbcIdentityInventoryRepository implements IdentityInventoryRepository {
    private final JdbcTemplate jdbc;

    public JdbcIdentityInventoryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public IdentityInventory saveImported(IdentityInventory item) {
        try {
            jdbc.update("INSERT INTO identity_inventory(name_ciphertext,name_key_version,identity_number_ciphertext,identity_number_hash,identity_number_key_version,used) VALUES (?,?,?,?,?,0)",
                    item.nameCiphertext(), item.nameKeyVersion(), item.identityNumberCiphertext(), item.identityNumberHash(), item.identityNumberKeyVersion());
            Long id = jdbc.queryForObject("SELECT id FROM identity_inventory WHERE identity_number_hash=?", Long.class, item.identityNumberHash());
            return findById(id).orElseThrow();
        } catch (DuplicateKeyException ex) {
            throw ex;
        }
    }

    @Override
    public boolean existsByIdentityNumberHash(String hash) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM identity_inventory WHERE identity_number_hash=?", Integer.class, hash);
        return count != null && count > 0;
    }

    @Override
    public Optional<IdentityInventory> findFirstAvailableForUpdate() {
        List<IdentityInventory> rows = jdbc.query("SELECT * FROM identity_inventory WHERE used=0 ORDER BY id LIMIT 1 FOR UPDATE", this::map);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<IdentityInventory> findById(Long id) {
        List<IdentityInventory> rows = jdbc.query("SELECT * FROM identity_inventory WHERE id=?", this::map, id);
        return rows.stream().findFirst();
    }

    @Override
    public Optional<IdentityInventory> findByIdForUpdate(Long id) {
        List<IdentityInventory> rows = jdbc.query(
                "SELECT * FROM identity_inventory WHERE id=? FOR UPDATE",
                this::map,
                id);
        return rows.stream().findFirst();
    }

    @Override
    public IdentityInventorySearchResult search(IdentityInventorySearchCriteria criteria) {
        String filter = criteria.used() == null ? "" : " WHERE used=" + (criteria.used() ? "1" : "0");
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM identity_inventory" + filter, Long.class);
        Long used = jdbc.queryForObject("SELECT COUNT(*) FROM identity_inventory WHERE used=1", Long.class);
        long totalElements = total == null ? 0 : total;
        int offset = criteria.page() * criteria.size();
        List<IdentityInventory> items = jdbc.query("SELECT * FROM identity_inventory" + filter + " ORDER BY id DESC LIMIT ? OFFSET ?", this::map, criteria.size(), offset);
        long totalPages = (totalElements + criteria.size() - 1) / criteria.size();
        return new IdentityInventorySearchResult(items, totalElements, totalPages, totalElements - (used == null ? 0 : used), used == null ? 0 : used);
    }

    @Override
    public boolean markUsed(Long id, Long userId, LocalDateTime usedAt) {
        return jdbc.update("UPDATE identity_inventory SET used=1,used_by_user_id=?,used_at=? WHERE id=? AND used=0", userId, Timestamp.valueOf(usedAt), id) == 1;
    }

    @Override
    public boolean deleteUnused(Long id) {
        return jdbc.update("DELETE FROM identity_inventory WHERE id=? AND used=0", id) == 1;
    }

    private IdentityInventory map(ResultSet rs, int row) throws SQLException {
        return new IdentityInventory(rs.getLong("id"), rs.getString("name_ciphertext"), rs.getString("name_key_version"),
                rs.getString("identity_number_ciphertext"), rs.getString("identity_number_hash"), rs.getString("identity_number_key_version"),
                rs.getBoolean("used"), rs.getObject("used_by_user_id", Long.class), timestamp(rs.getTimestamp("used_at")), timestamp(rs.getTimestamp("created_at")));
    }

    private static LocalDateTime timestamp(Timestamp value) { return value == null ? null : value.toLocalDateTime(); }
}
