package com.obsidiansecureshield.payment

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import spock.lang.Specification

import java.time.Duration

class JdbcDistributedLockSpec extends Specification {

    private final JdbcTemplate jdbcTemplate = Mock()

    def "a free key is acquired with an insert"() {
        given:
        def lock = new JdbcDistributedLock(jdbcTemplate)

        when:
        def acquired = lock.acquire("payment:alice", "owner-1", Duration.ofSeconds(10))

        then:
        1 * jdbcTemplate.update({ it.startsWith("insert into payment_locks") }, "payment:alice", "owner-1", _) >> 1
        acquired
    }

    def "an insert that affects no rows is not acquired"() {
        given:
        def lock = new JdbcDistributedLock(jdbcTemplate)

        when:
        def acquired = lock.acquire("payment:alice", "owner-1", Duration.ofSeconds(10))

        then:
        1 * jdbcTemplate.update({ it.startsWith("insert into payment_locks") }, "payment:alice", "owner-1", _) >> 0
        !acquired
    }

    def "a held key is taken over only when the previous lock has expired"() {
        given:
        def lock = new JdbcDistributedLock(jdbcTemplate)

        when:
        def acquired = lock.acquire("payment:alice", "owner-2", Duration.ofSeconds(10))

        then:
        1 * jdbcTemplate.update({ it.startsWith("insert into payment_locks") }, _, _, _) >>
            { throw new DataIntegrityViolationException("duplicate key") }
        1 * jdbcTemplate.update({ it.startsWith("update payment_locks") }, "owner-2", _, "payment:alice", _) >> 1
        acquired
    }

    def "a live lock owned by another instance is not taken"() {
        given:
        def lock = new JdbcDistributedLock(jdbcTemplate)

        when:
        def acquired = lock.acquire("payment:alice", "owner-3", Duration.ofSeconds(10))

        then:
        1 * jdbcTemplate.update({ it.startsWith("insert into payment_locks") }, _, _, _) >>
            { throw new DataIntegrityViolationException("duplicate key") }
        1 * jdbcTemplate.update({ it.startsWith("update payment_locks") }, _, _, _, _) >> 0
        !acquired
    }

    def "release only deletes the caller's own lock"() {
        given:
        def lock = new JdbcDistributedLock(jdbcTemplate)

        when:
        lock.release("payment:alice", "owner-1")

        then:
        1 * jdbcTemplate.update({ it.startsWith("delete from payment_locks") }, "payment:alice", "owner-1") >> 1
    }
}
