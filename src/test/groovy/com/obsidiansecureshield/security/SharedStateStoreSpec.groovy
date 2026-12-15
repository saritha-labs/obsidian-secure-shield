package com.obsidiansecureshield.security

import spock.lang.Specification

import java.time.Duration

class SharedStateStoreSpec extends Specification {

    private final InMemorySharedStateStore store = new InMemorySharedStateStore()

    def "the first claim wins and a second claim is refused"() {
        expect:
        store.putIfAbsent("key-1", "1", Duration.ofMinutes(10))
        !store.putIfAbsent("key-1", "2", Duration.ofMinutes(10))
        store.get("key-1").get() == "1"
    }

    def "an expired key can be claimed again"() {
        given:
        store.putIfAbsent("key-2", "1", Duration.ZERO)

        expect:
        store.get("key-2").isEmpty()
        store.putIfAbsent("key-2", "2", Duration.ofMinutes(1))
        store.get("key-2").get() == "2"
    }

    def "put, exists and delete work together"() {
        when:
        store.put("lock:alice", "1", Duration.ofMinutes(1))

        then:
        store.exists("lock:alice")

        when:
        store.delete("lock:alice")

        then:
        !store.exists("lock:alice")
        store.get("lock:alice").isEmpty()
    }

    def "increment counts and starts again after expiry"() {
        expect:
        store.increment("fail:alice", Duration.ofMinutes(1)) == 1
        store.increment("fail:alice", Duration.ofMinutes(1)) == 2
        store.increment("fail:alice", Duration.ofMinutes(1)) == 3

        when:
        store.put("fail:alice", "1", Duration.ZERO)

        then:
        store.increment("fail:alice", Duration.ofMinutes(1)) == 1
    }

    def "increment treats a non-numeric stored value as a fresh counter"() {
        given:
        store.put("bad:alice", "not-a-number", Duration.ofMinutes(1))

        expect:
        store.increment("bad:alice", Duration.ofMinutes(1)) == 1
    }

    def "putIfAbsent overwrites an expired entry"() {
        given:
        store.put("exp:key", "old", Duration.ZERO)

        expect:
        store.putIfAbsent("exp:key", "new", Duration.ofMinutes(1))
        store.get("exp:key").get() == "new"
    }
}
