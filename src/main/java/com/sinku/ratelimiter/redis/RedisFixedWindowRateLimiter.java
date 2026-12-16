package com.sinku.ratelimiter.redis;

import com.sinku.ratelimiter.service.RateLimiter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

public class RedisFixedWindowRateLimiter implements RateLimiter {

    private static final String LUA = """
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('PTTL', KEYS[1])
            if ttl < 0 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
              ttl = tonumber(ARGV[1])
            end
            return {count, ttl}
            """;

    private static final DefaultRedisScript<List> SCRIPT = new DefaultRedisScript<>(LUA, List.class);

    private final StringRedisTemplate redis;
    private final int limit;
    private final long windowMs;

    public RedisFixedWindowRateLimiter(StringRedisTemplate redis, int limit, long windowMs) {
        this.redis = redis;
        this.limit = limit;
        this.windowMs = windowMs;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Decision check(String key) {
        List<Long> result = (List<Long>) redis.execute(
                SCRIPT, List.of("rl:fixed:" + key), String.valueOf(windowMs));

        long count = result.get(0);
        long ttlMs = result.get(1);

        if (count <= limit) {
            return new Decision(true, limit - count, 0);
        }

        long retryAfter = Math.max(1, (ttlMs + 999) / 1000);
        return new Decision(false, 0, retryAfter);
    }
}