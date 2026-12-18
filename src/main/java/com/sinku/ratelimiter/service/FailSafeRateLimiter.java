package com.sinku.ratelimiter.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;

import java.util.concurrent.atomic.AtomicLong;

public class FailSafeRateLimiter implements RateLimiter {

    public enum Policy {
        OPEN, CLOSED;

        public static Policy from(String value) {
            return "closed".equalsIgnoreCase(value) ? CLOSED : OPEN;
        }
    }

    private static final Logger log = LoggerFactory.getLogger(FailSafeRateLimiter.class);
    private static final long LOG_INTERVAL_MS = 10_000;

    private final RateLimiter delegate;
    private final Policy policy;
    private final int limit;
    private final String name;
    private final AtomicLong lastLogMs = new AtomicLong(0);

    public FailSafeRateLimiter(RateLimiter delegate, Policy policy, int limit, String name) {
        this.delegate = delegate;
        this.policy = policy;
        this.limit = limit;
        this.name = name;
    }

    @Override
    public Decision check(String key) {
        try {
            return delegate.check(key);
        } catch (DataAccessException e) {
            logThrottled(e);

            if (policy == Policy.OPEN) {
                return new Decision(true, limit, 0);   // limit skip, request allow
            }
            return new Decision(false, 0, 1);          // request reject, 1 sec baad retry
        }
    }


    private void logThrottled(DataAccessException e) {
        long now = System.currentTimeMillis();
        long last = lastLogMs.get();
        if (now - last >= LOG_INTERVAL_MS && lastLogMs.compareAndSet(last, now)) {
            log.warn("{} limiter failed ({}), policy={}",
                    name, e.getClass().getSimpleName(), policy);
        }
    }
}