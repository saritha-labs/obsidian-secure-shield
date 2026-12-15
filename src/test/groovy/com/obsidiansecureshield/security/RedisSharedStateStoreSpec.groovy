package com.obsidiansecureshield.security

import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import spock.lang.Specification

import java.time.Duration
import java.util.Optional

class RedisSharedStateStoreSpec extends Specification {

    private final StringRedisTemplate redis = Mock()
    private final ValueOperations<String, String> ops = Mock()

    def setup() {
        redis.opsForValue() >> ops
    }

    def "putIfAbsent returns true only when Redis confirms"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        def a = store.putIfAbsent("key", "v", Duration.ofMinutes(1))

        then:
        1 * ops.setIfAbsent("key", "v", Duration.ofMinutes(1)) >> true
        a

        when:
        def b = store.putIfAbsent("key", "v", Duration.ofMinutes(1))

        then:
        1 * ops.setIfAbsent("key", "v", Duration.ofMinutes(1)) >> false
        !b

        when:
        def c = store.putIfAbsent("key", "v", Duration.ofMinutes(1))

        then:
        1 * ops.setIfAbsent("key", "v", Duration.ofMinutes(1)) >> null
        !c
    }

    def "get returns the value or empty"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        def v = store.get("key")

        then:
        1 * ops.get("key") >> "value"
        v == Optional.of("value")

        when:
        def e = store.get("missing")

        then:
        1 * ops.get("missing") >> null
        e == Optional.empty()
    }

    def "put sets the value"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        store.put("key", "v", Duration.ofMinutes(1))

        then:
        1 * ops.set("key", "v", Duration.ofMinutes(1))
    }

    def "delete removes the key"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        store.delete("key")

        then:
        1 * redis.delete("key")
    }

    def "exists reflects hasKey"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        def yes = store.exists("key")

        then:
        1 * redis.hasKey("key") >> true
        yes

        when:
        def no = store.exists("missing")

        then:
        1 * redis.hasKey("missing") >> false
        !no

        when:
        def nil = store.exists("nil")

        then:
        1 * redis.hasKey("nil") >> null
        !nil
    }

    def "increment returns the count and sets expiry on first"() {
        given:
        def store = new RedisSharedStateStore(redis)

        when:
        def n = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * ops.increment("key") >> 1L
        1 * redis.expire("key", Duration.ofMinutes(1)) >> true
        n == 1

        when:
        def n2 = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * ops.increment("key") >> 5L
        0 * redis.expire(_, _)
        n2 == 5

        when:
        def n3 = store.increment("key", Duration.ofMinutes(1))

        then:
        1 * ops.increment("key") >> null
        n3 == 1
    }
}
