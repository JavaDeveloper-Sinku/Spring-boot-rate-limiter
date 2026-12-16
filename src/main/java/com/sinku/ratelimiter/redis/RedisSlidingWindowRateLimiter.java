package com.sinku.ratelimiter.redis;

import com.sinku.ratelimiter.service.RateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;
import java.util.UUID;

public class RedisSlidingWindowRateLimiter implements RateLimiter {

    private static final String LUA = """
            local t = redis.call('TIME')
            local nowMs = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local windowMs = tonumber(ARGV[1])
            local limit = tonumber(ARGV[2])

            redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', nowMs - windowMs)
            local count = redis.call('ZCARD', KEYS[1])

            if count < limit then
              redis.call('ZADD', KEYS[1], nowMs, ARGV[3])
              redis.call('PEXPIRE', KEYS[1], windowMs)
              return {1, limit - count - 1, 0}
            end

            local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
            return {0, 0, tonumber(oldest[2]) + windowMs - nowMs}
            """;

    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    private final StringRedisTemplate redis;
    private final int limit;
    private final long windowMs;

    public RedisSlidingWindowRateLimiter(StringRedisTemplate redis, int limit, long windowMs) {
        this.redis = redis;
        this.limit = limit;
        this.windowMs = windowMs;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Decision check(String key) {
        List<Long> result = (List<Long>) redis.execute(
                SCRIPT,
                List.of("rl:sliding:" + key),
                String.valueOf(windowMs),
                String.valueOf(limit),
                UUID.randomUUID().toString());

        boolean allowed = result.get(0) == 1L;
        if (allowed) {
            return new Decision(true, result.get(1), 0);
        }

        long retryAfter = Math.max(1, (result.get(2) + 999) / 1000);
        return new Decision(false, 0, retryAfter);
    }
}