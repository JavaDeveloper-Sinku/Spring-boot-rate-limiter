package com.sinku.ratelimiter.service;

import com.sinku.ratelimiter.annotation.RateLimit;
import com.sinku.ratelimiter.redis.RedisFixedWindowRateLimiter;
import com.sinku.ratelimiter.redis.RedisSlidingWindowRateLimiter;
import com.sinku.ratelimiter.redis.RedisTokenBucketRateLimiter;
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
    private final FailSafeRateLimiter.Policy policy;
    private final ObjectProvider<StringRedisTemplate> redisProvider;

    @Autowired
    public RateLimiterRegistry(@Value("${ratelimit.store:memory}") String store,
                               @Value("${ratelimit.on-redis-failure:open}") String onFailure,
                               ObjectProvider<StringRedisTemplate> redisProvider) {
        this.useRedis = "redis".equalsIgnoreCase(store);
        this.policy = FailSafeRateLimiter.Policy.from(onFailure);
        this.redisProvider = redisProvider;
        log.info("Rate limiter store = {}", useRedis ? "redis" : "memory");
        if (useRedis) {
            log.info("Redis failure policy = {}", policy);
        }
    }


    public RateLimiterRegistry() {
        this.useRedis = false;
        this.policy = FailSafeRateLimiter.Policy.OPEN;
        this.redisProvider = null;
    }

    public RateLimiter get(RateLimit.Algorithm algorithm, int limit, long windowMs) {
        String id = algorithm + ":" + limit + ":" + windowMs;
        return limiters.computeIfAbsent(id, ignored -> create(algorithm, limit, windowMs));
    }

    private RateLimiter create(RateLimit.Algorithm algorithm, int limit, long windowMs) {
        return switch (algorithm) {
            case FIXED_WINDOW -> useRedis
                    ? failSafe(new RedisFixedWindowRateLimiter(redisProvider.getObject(), limit, windowMs),
                    algorithm, limit)
                    : new FixedWindowRateLimiter(limit, windowMs);
            case SLIDING_WINDOW -> useRedis
                    ? failSafe(new RedisSlidingWindowRateLimiter(redisProvider.getObject(), limit, windowMs),
                    algorithm, limit)
                    : new SlidingWindowRateLimiter(limit, windowMs);
            case TOKEN_BUCKET -> useRedis
                    ? failSafe(new RedisTokenBucketRateLimiter(redisProvider.getObject(), limit, windowMs),
                    algorithm, limit)
                    : new TokenBucketRateLimiter(limit, windowMs);
        };
    }

    private RateLimiter failSafe(RateLimiter redisLimiter, RateLimit.Algorithm algorithm, int limit) {
        return new FailSafeRateLimiter(redisLimiter, policy, limit, algorithm.name());
    }
}