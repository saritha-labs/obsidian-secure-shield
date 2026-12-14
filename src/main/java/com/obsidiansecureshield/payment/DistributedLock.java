package com.obsidiansecureshield.payment;

import java.time.Duration;

/**
 * Lock that works across instances. A local JVM lock does not protect money
 * when two application instances serve the same member at the same time.
 */
public interface DistributedLock {

    /**
     * @param key   resource name, for example "payment:alice"
     * @param owner unique token for this holder, used to release only our own lock
     * @param ttl   the lock expires on its own so a crash cannot block payments
     * @return true when the lock is now held by this owner
     */
    boolean acquire(String key, String owner, Duration ttl);

    void release(String key, String owner);
}
