package com.sinku.ratelimiter.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import java.time.Duration;
import java.util.function.LongSupplier;

public class TokenBucketRateLimiter implements RateLimiter {

    private final int capacity;
    private final double refillPerMs;
    private final LongSupplier clockMs;
    private final Cache<String, Bucket> buckets;

    public TokenBucketRateLimiter(int capacity, long windowMs) {
        this(capacity, windowMs, System::currentTimeMillis);
    }

    TokenBucketRateLimiter(int capacity, long windowMs, LongSupplier clockMs) {
        this.capacity = capacity;

        this.refillPerMs = (double) capacity / windowMs;
        this.clockMs = clockMs;

        this.buckets = Caffeine.newBuilder()
                .expireAfterAccess(Duration.ofMillis(windowMs))
                .maximumSize(100_000)
                .build();
    }

    @Override
    public Decision check(String key) {
        Bucket bucket = buckets.get(key, k -> new Bucket(capacity, clockMs.getAsLong()));

        synchronized (bucket) {
            long now = clockMs.getAsLong();

            long elapsedMs = Math.max(0, now - bucket.lastRefillMs);
            bucket.tokens = Math.min(capacity, bucket.tokens + elapsedMs * refillPerMs);
            bucket.lastRefillMs = now;

            if (bucket.tokens >= 1.0) {
                bucket.tokens -= 1.0;
                return new Decision(true, (long) Math.floor(bucket.tokens), 0);
            }

            double missingTokens = 1.0 - bucket.tokens;
            long waitMs = (long) Math.ceil(missingTokens / refillPerMs);
            long retryAfter = Math.max(1, (waitMs + 999) / 1000);
            return new Decision(false, 0, retryAfter);
        }
    }

    private static final class Bucket {
        private double tokens;
        private long lastRefillMs;

        private Bucket(double tokens, long nowMs) {
            this.tokens = tokens;
            this.lastRefillMs = nowMs;
        }
    }
}