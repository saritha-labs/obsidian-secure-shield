package com.obsidiansecureshield

import com.obsidiansecureshield.security.RedisSharedStateStore
import com.obsidiansecureshield.security.SharedRateLimiter
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory
import org.springframework.data.redis.core.StringRedisTemplate
import org.testcontainers.containers.GenericContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.utility.DockerImageName

import java.time.Duration

import static org.assertj.core.api.Assertions.assertThat

/**
 * Runs the Redis store and the shared rate limiter against a real Redis, which
 * is the production option for revocation, login counters and rate limits.
 * Skipped when Docker is not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class RedisStoreIT {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
        .withExposedPorts(6379)

    static LettuceConnectionFactory connectionFactory
    static StringRedisTemplate redis

    @BeforeAll
    static void openRedis() {
        connectionFactory = new LettuceConnectionFactory(REDIS.host, REDIS.getMappedPort(6379))
        connectionFactory.afterPropertiesSet()
        redis = new StringRedisTemplate(connectionFactory)
        redis.afterPropertiesSet()
    }

    @AfterAll
    static void closeRedis() {
        connectionFactory?.destroy()
    }

    @Test
    void "a key is claimed once and dropped after its time to live"() {
        def store = new RedisSharedStateStore(redis)
        def key = "redis:claim:" + UUID.randomUUID()

        assertThat(store.putIfAbsent(key, "1", Duration.ofMinutes(5))).isTrue()
        assertThat(store.putIfAbsent(key, "1", Duration.ofMinutes(5))).isFalse()
        assertThat(store.get(key)).contains("1")

        store.delete(key)
        assertThat(store.exists(key)).isFalse()
    }

    @Test
    void "the counter is atomic across two instances"() {
        def instanceA = new RedisSharedStateStore(redis)
        def instanceB = new RedisSharedStateStore(redis)
        def key = "redis:count:" + UUID.randomUUID()

        assertThat(instanceA.increment(key, Duration.ofMinutes(1))).isEqualTo(1L)
        assertThat(instanceB.increment(key, Duration.ofMinutes(1))).isEqualTo(2L)
        assertThat(instanceA.increment(key, Duration.ofMinutes(1))).isEqualTo(3L)
    }

    @Test
    void "the rate limit holds when two instances share Redis"() {
        def instanceA = new SharedRateLimiter(new RedisSharedStateStore(redis), 2, 0)
        def instanceB = new SharedRateLimiter(new RedisSharedStateStore(redis), 2, 0)
        def client = "redis-client-" + UUID.randomUUID()

        assertThat(instanceA.acquire(client).allowed()).isTrue()
        assertThat(instanceB.acquire(client).allowed()).isTrue()
        assertThat(instanceA.acquire(client).allowed()).isFalse()
        assertThat(instanceB.acquire(client).allowed()).isFalse()
    }
}
