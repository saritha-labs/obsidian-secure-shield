package com.obsidiansecureshield.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * Removes expired rows from the database-backed shared state.
 *
 * <p>Keys are ignored as soon as they expire, but rate-limit windows create a new
 * key every few seconds, so the table would grow without this job. Redis drops
 * expired keys itself, so this class only runs with the jdbc store.</p>
 */
@Configuration
@ConditionalOnProperty(name = "shield.state.store", havingValue = "jdbc")
public class SharedStateCleanup {

    private static final Logger LOG = LoggerFactory.getLogger(SharedStateCleanup.class);

    private final JdbcTemplate jdbcTemplate;

    public SharedStateCleanup(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Scheduled(fixedDelayString = "${shield.state.cleanup-interval:PT1H}")
    public void purgeExpired() {
        int removed = jdbcTemplate.update("delete from shared_state where expires_at <= ?",
            Timestamp.from(Instant.now()));
        if (removed > 0) {
            LOG.info("Removed {} expired shared state rows", removed);
        }
    }
}
