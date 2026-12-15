package com.obsidiansecureshield.security

import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import spock.lang.Specification

import java.time.Duration

class JdbcSharedStateStoreSpec extends Specification {

    private final JdbcTemplate jdbc = Mock()

    def "putIfAbsent succeeds when the insert affects a row"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def claimed = store.putIfAbsent("key", "v", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("delete from shared_state") }, "key", _) 
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key", "v", _) >> 1
        claimed
    }

    def "putIfAbsent returns false when the insert fails"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def claimed = store.putIfAbsent("key", "v", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("delete from shared_state") }, "key", _) 
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key", "v", _) >> { throw new DataIntegrityViolationException("dup") }
        !claimed
    }

    def "get returns the stored value or empty"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def value = store.get("key")

        then:
        1 * jdbc.queryForList({ it.toString().startsWith("select store_value") }, String.class, "key", _) >> ["v"]
        value == Optional.of("v")

        when:
        def empty = store.get("missing")

        then:
        1 * jdbc.queryForList({ it.toString().startsWith("select store_value") }, String.class, "missing", _) >> []
        empty == Optional.empty()
    }

    def "put updates an existing row or inserts a new one"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        store.put("key", "v", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") }, "v", _, "key") >> 1

        when:
        store.put("key2", "v2", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") }, "v2", _, "key2") >> 0
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key2", "v2", _) >> 1
    }

    def "put inserts then falls back to update on a race"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        store.put("key", "v", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") }, "v", _, "key") >> 0
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key", "v", _) >> { throw new DataIntegrityViolationException("dup") }
        1 * jdbc.update({ it.toString().startsWith("update shared_state") }, "v", _, "key") >> 1
    }

    def "delete removes the row"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        store.delete("key")

        then:
        1 * jdbc.update({ it.toString().startsWith("delete from shared_state") }, "key") >> 1
    }

    def "exists reflects get"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)
        jdbc.queryForList(_, String.class, "key", _) >> ["v"]

        expect:
        store.exists("key")
    }

    def "increment returns 1 on a fresh insert"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def n = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") && it.toString().contains("cast") }, _, "key", _) >> 0
        1 * jdbc.update({ it.toString().startsWith("delete from shared_state") }, "key", _) 
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key", "1", _) >> 1
        n == 1
    }

    def "increment falls back to update on a race and reads the value"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def n = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") && it.toString().contains("cast") }, _, "key", _) >> 0
        1 * jdbc.update({ it.toString().startsWith("delete from shared_state") }, "key", _) 
        1 * jdbc.update({ it.toString().startsWith("insert into shared_state") }, "key", "1", _) >> { throw new DataIntegrityViolationException("dup") }
        1 * jdbc.update({ it.toString().startsWith("update shared_state") && it.toString().contains("cast") }, _, "key", _) >> 1
        1 * jdbc.queryForList({ it.toString().startsWith("select store_value") }, String.class, "key", _) >> ["2"]
        n == 2
    }

    def "increment returns the parsed value when the update succeeds"() {
        given:
        def store = new JdbcSharedStateStore(jdbc)

        when:
        def n = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * jdbc.update({ it.toString().startsWith("update shared_state") && it.toString().contains("cast") }, _, "key", _) >> 1
        1 * jdbc.queryForList({ it.toString().startsWith("select store_value") }, String.class, "key", _) >> ["3"]
        n == 3
    }
}
