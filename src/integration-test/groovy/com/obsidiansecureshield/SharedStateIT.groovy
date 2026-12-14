package com.obsidiansecureshield

import com.obsidiansecureshield.security.JdbcSharedStateStore
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate

import java.time.Duration

/**
 * The JDBC store is the multi-instance option when Redis is not available.
 * This test runs its real SQL against the test database.
 */
class SharedStateIT extends AbstractIT {

    @Autowired
    JdbcTemplate jdbcTemplate

    def "two instances cannot claim the same idempotency key"() {
        given:
        def instanceA = new JdbcSharedStateStore(jdbcTemplate)
        def instanceB = new JdbcSharedStateStore(jdbcTemplate)
        def key = "it:key:" + UUID.randomUUID()

        expect:
        instanceA.putIfAbsent(key, "1", Duration.ofMinutes(5))
        !instanceB.putIfAbsent(key, "1", Duration.ofMinutes(5))
        instanceB.get(key).get() == "1"
    }

    def "login failures are counted atomically and the lock is visible to every instance"() {
        given:
        def instanceA = new JdbcSharedStateStore(jdbcTemplate)
        def instanceB = new JdbcSharedStateStore(jdbcTemplate)
        def key = "it:fail:" + UUID.randomUUID()

        expect:
        instanceA.increment(key, Duration.ofMinutes(5)) == 1
        instanceB.increment(key, Duration.ofMinutes(5)) == 2
        instanceA.increment(key, Duration.ofMinutes(5)) == 3

        and:
        instanceA.put("it:lock:" + key, "1", Duration.ofMinutes(5))
        instanceB.exists("it:lock:" + key)
    }

    def "an expired key is dropped and can be claimed again"() {
        given:
        def store = new JdbcSharedStateStore(jdbcTemplate)
        def key = "it:expired:" + UUID.randomUUID()
        store.putIfAbsent(key, "1", Duration.ZERO)

        expect:
        store.get(key).isEmpty()
        store.putIfAbsent(key, "2", Duration.ofMinutes(5))
    }
}
