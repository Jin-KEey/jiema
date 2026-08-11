package com.apistation.wallet.internal.infrastructure;

import com.apistation.wallet.internal.domain.WalletPostingLockRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcWalletPostingLockRepository implements WalletPostingLockRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcWalletPostingLockRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean lockUser(Long userId) {
        return !jdbcTemplate.queryForList(
                "select id from sys_user where id = ? for update",
                Long.class,
                userId).isEmpty();
    }

    @Override
    public boolean lockUserForAccount(Long accountId) {
        Long userId = jdbcTemplate.query(
                "select user_id from wallet_account where id = ?",
                statement -> statement.setLong(1, accountId),
                result -> result.next() ? result.getLong(1) : null);
        return userId != null && lockUser(userId);
    }
}
