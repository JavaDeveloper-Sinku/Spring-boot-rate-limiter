package com.sinku.ratelimiter.service;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class FailSafeRateLimiterTest {

    private static final RateLimiter REDIS_DOWN = key -> {
        throw new QueryTimeoutException("redis down");
    };

    @Test
    void openPolicyAllowsRequestWhenRedisFails() {
        var limiter = new FailSafeRateLimiter(REDIS_DOWN, FailSafeRateLimiter.Policy.OPEN, 5, "test");

        var decision = limiter.check("k");

        assertTrue(decision.allowed());
        assertEquals(5, decision.remaining());
    }

    @Test
    void closedPolicyRejectsRequestWhenRedisFails() {
        var limiter = new FailSafeRateLimiter(REDIS_DOWN, FailSafeRateLimiter.Policy.CLOSED, 5, "test");

        var decision = limiter.check("k");

        assertFalse(decision.allowed());
        assertEquals(1, decision.retryAfterSeconds());
    }

    @Test
    void healthyDelegateAnswerIsPassedThroughUnchanged() {
        RateLimiter healthy = key -> new RateLimiter.Decision(false, 0, 7);
        var limiter = new FailSafeRateLimiter(healthy, FailSafeRateLimiter.Policy.OPEN, 5, "test");

        assertEquals(new RateLimiter.Decision(false, 0, 7), limiter.check("k"));
    }

    @Test
    void nonRedisBugsAreNotSwallowed() {
        RateLimiter buggy = key -> {
            throw new IllegalStateException("bug");
        };
        var limiter = new FailSafeRateLimiter(buggy, FailSafeRateLimiter.Policy.OPEN, 5, "test");

        assertThrows(IllegalStateException.class, () -> limiter.check("k"));
    }

    @Test
    void policyParsingDefaultsToOpen() {
        assertEquals(FailSafeRateLimiter.Policy.CLOSED, FailSafeRateLimiter.Policy.from("closed"));
        assertEquals(FailSafeRateLimiter.Policy.CLOSED, FailSafeRateLimiter.Policy.from("CLOSED"));
        assertEquals(FailSafeRateLimiter.Policy.OPEN, FailSafeRateLimiter.Policy.from("open"));
        assertEquals(FailSafeRateLimiter.Policy.OPEN, FailSafeRateLimiter.Policy.from(null));
        assertEquals(FailSafeRateLimiter.Policy.OPEN, FailSafeRateLimiter.Policy.from("garbage"));
    }
}