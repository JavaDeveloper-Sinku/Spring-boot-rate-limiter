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

class RedisFixedWindowRateLimiterTest {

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
            redis.delete("rl:fixed:" + key);
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    @Test
    void allowsLimitThenRejects() {
        var limiter = new RedisFixedWindowRateLimiter(redis, 5, 10_000);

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
    void keyAlwaysGetsAnExpiry() {
        var limiter = new RedisFixedWindowRateLimiter(redis, 5, 10_000);
        limiter.check(key);

        Long ttlMs = redis.getExpire("rl:fixed:" + key, TimeUnit.MILLISECONDS);
        assertNotNull(ttlMs);
        assertTrue(ttlMs > 0 && ttlMs <= 10_000);
    }

    @Test
    void exactlyLimitRequestsAllowedUnderConcurrency() throws Exception {
        var limiter = new RedisFixedWindowRateLimiter(redis, 5, 10_000);
        int threads = 20;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        List<Future<Object>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();                      // sab threads ek saath chhootein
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

        assertEquals(5, allowed.get());             // 20 try,  5 allowed
    }
}