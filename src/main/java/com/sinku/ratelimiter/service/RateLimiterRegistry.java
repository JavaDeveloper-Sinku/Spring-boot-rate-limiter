package com.sinku.ratelimiter.service;

import com.sinku.ratelimiter.annotation.RateLimit;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class RateLimiterRegistry {

    private final ConcurrentMap<String, RateLimiter> limiters = new ConcurrentHashMap<>();

    public RateLimiter get(RateLimit.Algorithm algorithm, int limit, long windowMs) {
        String id = algorithm + ":" + limit + ":" + windowMs;

        return limiters.computeIfAbsent(id, ignored -> switch (algorithm) {
            case FIXED_WINDOW -> new FixedWindowRateLimiter(limit, windowMs);
            case SLIDING_WINDOW -> new SlidingWindowRateLimiter(limit, windowMs);
            case TOKEN_BUCKET -> new TokenBucketRateLimiter(limit, windowMs);
        });
    }
}