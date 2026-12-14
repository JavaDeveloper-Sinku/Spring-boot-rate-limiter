package com.sinku.ratelimiter.service;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class TokenBucketRateLimiterTest {

    @Test
    void allowsCapacityThenRejects() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new TokenBucketRateLimiter(5, 10_000, now::get);

        for (int expectedRemaining = 4; expectedRemaining >= 0; expectedRemaining--) {
            var decision = limiter.check("u1");
            assertTrue(decision.allowed());
            assertEquals(expectedRemaining, decision.remaining());
        }

        var rejected = limiter.check("u1");
        assertFalse(rejected.allowed());
        assertEquals(2, rejected.retryAfterSeconds());   // 1 token ko 2000 ms lagte hain
    }

    @Test
    void refillsOneTokenEveryTwoSeconds() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new TokenBucketRateLimiter(5, 10_000, now::get);

        for (int i = 0; i < 5; i++) {
            limiter.check("u1");                          // bucket khali
        }

        now.set(2_500);                                   // 1.25 token wapas
        assertTrue(limiter.check("u1").allowed());
        assertFalse(limiter.check("u1").allowed());       // sirf 0.25 bacha
    }

    @Test
    void bucketNeverExceedsCapacity() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new TokenBucketRateLimiter(5, 10_000, now::get);

        limiter.check("u1");                              // 5 -> 4

        now.set(60_000);                                  // bahut der idle
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.check("u1").allowed());    // cap 5 hi hai
        }
        assertFalse(limiter.check("u1").allowed());       // 6th reject
    }

    @Test
    void differentKeysHaveIndependentBuckets() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new TokenBucketRateLimiter(1, 10_000, now::get);

        assertTrue(limiter.check("a").allowed());
        assertFalse(limiter.check("a").allowed());
        assertTrue(limiter.check("b").allowed());
    }
}