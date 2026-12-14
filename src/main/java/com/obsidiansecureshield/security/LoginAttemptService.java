package com.obsidiansecureshield.security;

import com.obsidiansecureshield.exception.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Login throttling and account lockout. Counters and locks live in the shared
 * state store, so every instance sees the same failures and a lockout holds
 * even when the next request lands on another pod.
 */
@Service
public class LoginAttemptService {

    private static final Duration FAILURE_TTL = Duration.ofHours(24);

    private final SharedStateStore stateStore;
    private final int maxFailures;
    private final Duration lockDuration;

    public LoginAttemptService(int maxFailures, long lockMinutes) {
        this(new InMemorySharedStateStore(), maxFailures, lockMinutes);
    }

    @Autowired
    public LoginAttemptService(SharedStateStore stateStore,
                               @Value("${shield.login.max-failures}") int maxFailures,
                               @Value("${shield.login.lock-minutes}") long lockMinutes) {
        this.stateStore = stateStore;
        this.maxFailures = maxFailures;
        this.lockDuration = Duration.ofMinutes(lockMinutes);
    }

    public void rejectIfLocked(String username) {
        if (stateStore.exists(lockKey(username))) {
            throw new ApiException(HttpStatus.LOCKED, "Account is temporarily locked. Try again later.");
        }
    }

    /**
     * @return true when this failure reached the threshold
     */
    public boolean recordFailure(String username) {
        long failures = stateStore.increment(failureKey(username), FAILURE_TTL);
        if (failures >= maxFailures) {
            stateStore.put(lockKey(username), "1", lockDuration);
            return true;
        }
        return false;
    }

    public void reset(String username) {
        stateStore.delete(failureKey(username));
        stateStore.delete(lockKey(username));
    }

    public int remainingAttempts(String username) {
        String raw = stateStore.get(failureKey(username)).orElse("0");
        try {
            return Math.max(0, maxFailures - Integer.parseInt(raw));
        } catch (NumberFormatException ex) {
            return maxFailures;
        }
    }

    private static String failureKey(String username) {
        return "login:fail:" + username;
    }

    private static String lockKey(String username) {
        return "login:lock:" + username;
    }
}
