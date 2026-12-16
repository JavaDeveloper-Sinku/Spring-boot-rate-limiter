package com.sinku.ratelimiter.service;

import com.sinku.ratelimiter.annotation.RateLimit;
import com.sinku.ratelimiter.redis.RedisFixedWindowRateLimiter;
import com.sinku.ratelimiter.redis.RedisSlidingWindowRateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component
public class RateLimiterRegistry {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterRegistry.class);

    private final ConcurrentMap<String, RateLimiter> limiters = new ConcurrentHashMap<>();
    private final boolean useRedis;
    private final ObjectProvider<StringRedisTemplate> redisProvider;

    @Autowired
    public RateLimiterRegistry(@Value("${ratelimit.store:memory}") String store,
                               ObjectProvider<StringRedisTemplate> redisProvider) {
        this.useRedis = "redis".equalsIgnoreCase(store);
        this.redisProvider = redisProvider;
        log.info("Rate limiter store = {}", useRedis ? "redis" : "memory");
    }

    // RateLimitInterceptorTest ke liye: sirf in-memory
    public RateLimiterRegistry() {
        this.useRedis = false;
        this.redisProvider = null;
    }

    public RateLimiter get(RateLimit.Algorithm algorithm, int limit, long windowMs) {
        String id = algorithm + ":" + limit + ":" + windowMs;
        return limiters.computeIfAbsent(id, ignored -> create(algorithm, limit, windowMs));
    }

    private RateLimiter create(RateLimit.Algorithm algorithm, int limit, long windowMs) {
        return switch (algorithm) {
            case FIXED_WINDOW -> useRedis
                    ? new RedisFixedWindowRateLimiter(redisProvider.getObject(), limit, windowMs)
                    : new FixedWindowRateLimiter(limit, windowMs);
            case SLIDING_WINDOW -> useRedis
                    ? new RedisSlidingWindowRateLimiter(redisProvider.getObject(), limit, windowMs)
                    : new SlidingWindowRateLimiter(limit, windowMs);
            case TOKEN_BUCKET -> localOnly(algorithm, new TokenBucketRateLimiter(limit, windowMs));
        };
    }

    // Redis version abhi nahi bana, isliye chupke se in-memory na chale
    private RateLimiter localOnly(RateLimit.Algorithm algorithm, RateLimiter limiter) {
        if (useRedis) {
            log.warn("{} abhi Redis pe nahi hai, in-memory chal raha hai (distributed nahi)", algorithm);
        }
        return limiter;
    }
}