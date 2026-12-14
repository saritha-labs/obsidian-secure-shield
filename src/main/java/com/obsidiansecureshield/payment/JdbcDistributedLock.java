package com.obsidiansecureshield.payment;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/**
 * Database lock for single-writer payment work. The primary key on lock_key
 * makes the insert the atomic "acquire" step, which works the same on H2 and
 * PostgreSQL. An expired row can be taken over, so a crashed instance does not
 * block a member forever. The table comes from Flyway; the application user
 * needs no DDL rights.
 */
@Component
public class JdbcDistributedLock implements DistributedLock {

    private static final String INSERT =
        "insert into payment_locks (lock_key, lock_owner, expires_at) values (?, ?, ?)";
    private static final String TAKE_OVER = "update payment_locks set lock_owner = ?, expires_at = ? "
        + "where lock_key = ? and expires_at < ?";
    private static final String DELETE = "delete from payment_locks where lock_key = ? and lock_owner = ?";

    private final JdbcTemplate jdbcTemplate;

    public JdbcDistributedLock(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean acquire(String key, String owner, Duration ttl) {
        Instant now = Instant.now();
        Timestamp expiresAt = Timestamp.from(now.plus(ttl));
        try {
            return jdbcTemplate.update(INSERT, key, owner, expiresAt) == 1;
        } catch (DataAccessException ex) {
            // The row exists. Take it over only when the previous holder is gone.
            return jdbcTemplate.update(TAKE_OVER, owner, expiresAt, key, Timestamp.from(now)) == 1;
        }
    }

    @Override
    public void release(String key, String owner) {
        jdbcTemplate.update(DELETE, key, owner);
    }
}
