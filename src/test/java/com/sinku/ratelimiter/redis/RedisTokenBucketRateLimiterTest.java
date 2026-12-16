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

class RedisTokenBucketRateLimiterTest {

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
            redis.delete("rl:token:" + key);
        }
        if (factory != null) {
            factory.destroy();
        }
    }

    @Test
    void allowsCapacityThenRejects() {
        var limiter = new RedisTokenBucketRateLimiter(redis, 5, 10_000);

        for (int expectedRemaining = 4; expectedRemaining >= 0; expectedRemaining--) {
            var decision = limiter.check(key);
            assertTrue(decision.allowed());
            assertEquals(expectedRemaining, decision.remaining());
        }

        var rejected = limiter.check(key);
        assertFalse(rejected.allowed());
        // 1 token ko ~2 sec lagte hain
        assertTrue(rejected.retryAfterSeconds() >= 1 && rejected.retryAfterSeconds() <= 2);
    }

    @Test
    void refillsOverTime() throws Exception {
        // capacity 2, window 1000 ms => 1 token har 500 ms
        var limiter = new RedisTokenBucketRateLimiter(redis, 2, 1_000);

        assertTrue(limiter.check(key).allowed());
        assertTrue(limiter.check(key).allowed());
        assertFalse(limiter.check(key).allowed());     // bucket khali

        Thread.sleep(600);                             // ~1.2 token wapas

        assertTrue(limiter.check(key).allowed());      // 1 token mila
        assertFalse(limiter.check(key).allowed());     // sirf ~0.2 bacha
    }

    @Test
    void bucketNeverExceedsCapacity() throws Exception {
        var limiter = new RedisTokenBucketRateLimiter(redis, 2, 500);

        limiter.check(key);                            // 2 -> 1
        Thread.sleep(1_200);                           // bahut der idle

        assertTrue(limiter.check(key).allowed());
        assertTrue(limiter.check(key).allowed());
        assertFalse(limiter.check(key).allowed());     // capacity 2 hi hai
    }

    @Test
    void stateIsStoredAsHashWithExpiry() {
        var limiter = new RedisTokenBucketRateLimiter(redis, 5, 10_000);
        limiter.check(key);

        String redisKey = "rl:token:" + key;
        assertTrue(redis.opsForHash().hasKey(redisKey, "tokens"));
        assertTrue(redis.opsForHash().hasKey(redisKey, "ts"));

        Long ttlMs = redis.getExpire(redisKey, TimeUnit.MILLISECONDS);
        assertNotNull(ttlMs);
        assertTrue(ttlMs > 0 && ttlMs <= 10_000);
    }

    @Test
    void exactlyCapacityRequestsAllowedUnderConcurrency() throws Exception {
        var limiter = new RedisTokenBucketRateLimiter(redis, 5, 10_000);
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
    }
}