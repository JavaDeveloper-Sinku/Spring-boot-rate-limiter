package com.sinku.ratelimiter.service;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {

    @Test
    void fixedWindowRejectsAfterLimitAndResetsAfterWindow() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new FixedWindowRateLimiter(5, 10_000, now::get);

        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.check("u1").allowed());
        }

        now.set(3_000);
        var rejected = limiter.check("u1");
        assertFalse(rejected.allowed());
        assertEquals(7, rejected.retryAfterSeconds());   // 7000 ms bache

        now.set(10_000);
        assertTrue(limiter.check("u1").allowed());       // window reset
    }

    @Test
    void slidingWindowFreesSlotWhenOldestRequestExpires() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new SlidingWindowRateLimiter(5, 10_000, now::get);

        for (int i = 0; i < 5; i++) {
            now.set(i * 1_000L);                          // t = 0,1,2,3,4 sec
            assertTrue(limiter.check("u1").allowed());
        }

        now.set(5_000);
        var rejected = limiter.check("u1");
        assertFalse(rejected.allowed());
        assertEquals(5, rejected.retryAfterSeconds());    // t=0 wali 10s pe expire hogi

        now.set(10_000);
        assertTrue(limiter.check("u1").allowed());        // t=0 wali evict hui
    }

    @Test
    void differentKeysHaveIndependentLimits() {
        AtomicLong now = new AtomicLong(0);
        var limiter = new FixedWindowRateLimiter(1, 10_000, now::get);

        assertTrue(limiter.check("a").allowed());
        assertFalse(limiter.check("a").allowed());
        assertTrue(limiter.check("b").allowed());
    }

    @Test
    void fixedWindowAllowsBoundaryBurstButSlidingDoesNot() {
        AtomicLong now = new AtomicLong(0);
        var fixed = new FixedWindowRateLimiter(5, 10_000, now::get);
        var sliding = new SlidingWindowRateLimiter(5, 10_000, now::get);

        now.set(0);
        fixed.check("u1");
        sliding.check("u1");

        now.set(9_900);
        for (int i = 0; i < 4; i++) {
            fixed.check("u1");
            sliding.check("u1");
        }

        now.set(10_000);
        long fixedAllowed = 0;
        long slidingAllowed = 0;
        for (int i = 0; i < 5; i++) {
            if (fixed.check("u1").allowed()) fixedAllowed++;
            if (sliding.check("u1").allowed()) slidingAllowed++;
        }

        assertEquals(5, fixedAllowed);    // 0.1 sec mein total 9 requests nikal gayi
        assertEquals(1, slidingAllowed);  // limit respect hui
    }
}