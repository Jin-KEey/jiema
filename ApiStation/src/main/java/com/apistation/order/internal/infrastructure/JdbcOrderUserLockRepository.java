package com.apistation.order.internal.infrastructure;

import com.apistation.order.internal.domain.OrderUserLockRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcOrderUserLockRepository implements OrderUserLockRepository {

    private final JdbcTemplate jdbcTemplate;

    JdbcOrderUserLockRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean lockUser(Long userId) {
        return !jdbcTemplate.queryForList(
                "select id from sys_user where id = ? for update",
                Long.class,
                userId).isEmpty();
    }
}
