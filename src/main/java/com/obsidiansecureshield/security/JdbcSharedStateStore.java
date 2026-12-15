package com.obsidiansecureshield.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Database-backed store for multi-instance deployments without Redis. The
 * primary key on store_key makes "insert wins" an atomic claim, and the counter
 * is a single UPDATE, so two instances cannot both take the same idempotency key
 * or lose a login failure.
 */
@Component
@ConditionalOnProperty(name = "shield.state.store", havingValue = "jdbc")
public class JdbcSharedStateStore implements SharedStateStore {

    private static final String SELECT = "select store_value from shared_state "
        + "where store_key = ? and expires_at > ?";
    private static final String INSERT = "insert into shared_state (store_key, store_value, expires_at) "
        + "values (?, ?, ?)";
    private static final String UPDATE = "update shared_state set store_value = ?, expires_at = ? where store_key = ?";
    private static final String DELETE = "delete from shared_state where store_key = ?";
    private static final String DELETE_EXPIRED = "delete from shared_state where store_key = ? and expires_at <= ?";
    private static final String INCREMENT = "update shared_state set "
        + "store_value = cast(cast(store_value as bigint) + 1 as varchar(2048)), expires_at = ? "
        + "where store_key = ? and expires_at > ?";

    private final JdbcTemplate jdbcTemplate;

    public JdbcSharedStateStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public boolean putIfAbsent(String key, String value, Duration ttl) {
        Instant now = Instant.now();
        jdbcTemplate.update(DELETE_EXPIRED, key, Timestamp.from(now));
        try {
            jdbcTemplate.update(INSERT, key, value, Timestamp.from(now.plus(ttl)));
            return true;
        } catch (DataAccessException ex) {
            return false;
        }
    }

    @Override
    public Optional<String> get(String key) {
        List<String> rows = jdbcTemplate.queryForList(SELECT, String.class, key, Timestamp.from(Instant.now()));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public void put(String key, String value, Duration ttl) {
        Timestamp expiresAt = Timestamp.from(Instant.now().plus(ttl));
        if (jdbcTemplate.update(UPDATE, value, expiresAt, key) == 0) {
            try {
                jdbcTemplate.update(INSERT, key, value, expiresAt);
            } catch (DataAccessException ex) {
                jdbcTemplate.update(UPDATE, value, expiresAt, key);
            }
        }
    }

    @Override
    public void delete(String key) {
        jdbcTemplate.update(DELETE, key);
    }

    @Override
    public boolean exists(String key) {
        return get(key).isPresent();
    }

    @Override
    public long increment(String key, Duration ttl) {
        Instant now = Instant.now();
        Timestamp expiresAt = Timestamp.from(now.plus(ttl));
        int updated = jdbcTemplate.update(INCREMENT, expiresAt, key, Timestamp.from(now));
        if (updated == 0) {
            jdbcTemplate.update(DELETE_EXPIRED, key, Timestamp.from(now));
            try {
                jdbcTemplate.update(INSERT, key, "1", expiresAt);
                return 1;
            } catch (DataAccessException ex) {
                jdbcTemplate.update(INCREMENT, expiresAt, key, Timestamp.from(now));
            }
        }
        return Long.parseLong(get(key).orElse("1"));
    }
}
