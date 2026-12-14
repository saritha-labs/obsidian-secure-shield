package com.obsidiansecureshield

import com.obsidiansecureshield.config.SharedStateCleanup
import com.obsidiansecureshield.security.JdbcSharedStateStore
import com.obsidiansecureshield.security.SharedRateLimiter
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers

import java.sql.Timestamp
import java.time.Duration
import java.time.Instant

import static org.assertj.core.api.Assertions.assertThat

/**
 * Runs the real schema on PostgreSQL, not H2. Flyway applies V1 and V2, and
 * Hibernate validates the mappings against the result (the context fails to
 * start if they disagree). Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = ["shield.demo.seed=false"])
class PostgresSchemaIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl)
        registry.add("spring.datasource.username", POSTGRES::getUsername)
        registry.add("spring.datasource.password", POSTGRES::getPassword)
    }

    @Autowired
    JdbcTemplate jdbcTemplate

    @Test
    void "flyway migrations and the JPA validation pass on PostgreSQL"() {
        List<String> versions = jdbcTemplate.queryForList(
            "select version from flyway_schema_history where success = true order by installed_rank", String.class)
        assertThat(versions).contains("1", "2")

        Integer tables = jdbcTemplate.queryForObject(
            "select count(*) from information_schema.tables where table_schema = 'public'", Integer.class)
        assertThat(tables).isGreaterThanOrEqualTo(8)

        assertThat(jdbcTemplate.queryForObject("select count(*) from members", Integer.class)).isNotNull()
    }

    @Test
    void "two instances cannot claim the same key on PostgreSQL"() {
        def instanceA = new JdbcSharedStateStore(jdbcTemplate)
        def instanceB = new JdbcSharedStateStore(jdbcTemplate)
        def key = "pg:claim:" + UUID.randomUUID()

        assertThat(instanceA.putIfAbsent(key, "1", Duration.ofMinutes(5))).isTrue()
        assertThat(instanceB.putIfAbsent(key, "1", Duration.ofMinutes(5))).isFalse()
        assertThat(instanceB.get(key)).contains("1")
    }

    @Test
    void "the rate limit counts every instance in one counter on PostgreSQL"() {
        def instanceA = new SharedRateLimiter(new JdbcSharedStateStore(jdbcTemplate), 2, 0)
        def instanceB = new SharedRateLimiter(new JdbcSharedStateStore(jdbcTemplate), 2, 0)
        def client = "pg-client-" + UUID.randomUUID()

        assertThat(instanceA.acquire(client).allowed()).isTrue()
        assertThat(instanceB.acquire(client).allowed()).isTrue()
        assertThat(instanceA.acquire(client).allowed()).isFalse()
    }

    @Test
    void "expired shared state rows are removed by the cleanup job"() {
        def key = "pg:expired:" + UUID.randomUUID()
        jdbcTemplate.update("insert into shared_state (store_key, store_value, expires_at) values (?, ?, ?)",
            key, "1", Timestamp.from(Instant.now().minusSeconds(60)))

        new SharedStateCleanup(jdbcTemplate).purgeExpired()

        assertThat(jdbcTemplate.queryForObject(
            "select count(*) from shared_state where store_key = ?", Integer.class, key)).isZero()
    }
}
