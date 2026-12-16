package com.sinku.ratelimiter.redis;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RedisSlidingWindowRateLimiterTest {

    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private String key;

    @BeforeEach
    void setUp() {
        factory = new LettuceConnectionFactory("localhost", 6379);
        factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
        redis.afterPropertiesSet();

        boolean redisUp;
        try {
            redis.hasKey("ratelimiter-test-ping");   // Redis band ho to exception aayegi
            redisUp = true;
        } catch (Exception e) {
            redisUp = false;
        }
        assumeTrue(redisUp, "Redis localhost:6379 not working, test skip");

        key = "test-" + UUID.randomUUID();   // har test ki apni key
    }

    @AfterEach
    void tearDown() {
        if (redis != null && key != null) {
            redis.delete("rl:sliding:" + key);
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    @Test
    void allowsLimitThenRejects() {
        var limiter = new RedisSlidingWindowRateLimiter(redis, 5, 10_000);

        for (int expectedRemaining = 4; expectedRemaining >= 0; expectedRemaining--) {
            var decision = limiter.check(key);
            assertTrue(decision.allowed());
            assertEquals(expectedRemaining, decision.remaining());
        }

        var rejected = limiter.check(key);
        assertFalse(rejected.allowed());
        assertTrue(rejected.retryAfterSeconds() >= 1 && rejected.retryAfterSeconds() <= 10);
    }

    @Test
    void oldestRequestExpiresWhileNewerOneStaysInWindow() throws Exception {
        var limiter = new RedisSlidingWindowRateLimiter(redis, 2, 1_000);

        assertTrue(limiter.check(key).allowed());      // t ~ 0
        Thread.sleep(600);
        assertTrue(limiter.check(key).allowed());      // t ~ 600, count = 2
        assertFalse(limiter.check(key).allowed());     // limit full

        Thread.sleep(500);                             // t ~ 1100: pehli expire, doosri abhi window mein
        assertTrue(limiter.check(key).allowed());      // 1 slot khula
        assertFalse(limiter.check(key).allowed());     // phir full (600 wali + abhi wali)
    }

    @Test
    void rejectedRequestsAreNotStored() {
        var limiter = new RedisSlidingWindowRateLimiter(redis, 5, 10_000);

        for (int i = 0; i < 20; i++) {
            limiter.check(key);
        }

        Long stored = redis.opsForZSet().zCard("rl:sliding:" + key);
        assertEquals(5L, stored);                      // 20 koshish, sirf 5 entries
    }

    @Test
    void exactlyLimitRequestsAllowedUnderConcurrency() throws Exception {
        var limiter = new RedisSlidingWindowRateLimiter(redis, 5, 10_000);
        int threads = 20;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        List<Future<Object>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();                         // sab threads ek saath chhootein
                if (limiter.check(key).allowed()) {
                    allowed.incrementAndGet();
                }
                return null;
            }));
        }

        start.countDown();
        for (Future<Object> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(5, allowed.get());                // 20 koshish, sirf 5 allowed
        assertEquals(5L, redis.opsForZSet().zCard("rl:sliding:" + key));
    }
}